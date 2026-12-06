package com.flowbox.feature.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.flowbox.core.designsystem.FlowBoxGlassCard
import com.flowbox.core.designsystem.LocalFlowBoxColors
import com.flowbox.core.model.SniffedMediaItem
import com.flowbox.core.model.SniffedMediaType
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal val AUTO_SYNC_COOKIE_DOMAINS = setOf(
    "youtube.com",
    "bilibili.com",
    "facebook.com",
    "instagram.com",
    "x.com",
    "twitter.com",
    "tiktok.com",
    "threads.net",
    "gamer.com.tw",
    "twitch.tv",
)

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal const val DESKTOP_VIEWPORT_JS = """
(function(){
  try {
    if (!document || !document.head) return;
    var applyViewport = function() {
      var m = document.querySelector('meta[name="viewport"]');
      if (!m) {
        m = document.createElement('meta');
        m.name = 'viewport';
        document.head.appendChild(m);
      }
      var cur = m.getAttribute('content') || '';
      if (!m.dataset.flowboxInit) {
        m.dataset.flowboxInit = '1';
        m.setAttribute('content', 'width=1280, initial-scale=0.32, minimum-scale=0.15, maximum-scale=6.0, user-scalable=yes');
      } else if (
        cur.indexOf('width=1280') === -1 ||
        cur.indexOf('user-scalable=yes') === -1 ||
        cur.indexOf('user-scalable=no') !== -1 ||
        cur.indexOf('maximum-scale=1') !== -1
      ) {
        m.setAttribute('content', 'width=1280, minimum-scale=0.15, maximum-scale=6.0, user-scalable=yes');
      }
    };
    applyViewport();
    if (!document.getElementById('flowbox-desktop-zoom-css')) {
      var st = document.createElement('style');
      st.id = 'flowbox-desktop-zoom-css';
      st.textContent = [
        'html, body, ytd-app, ytd-app *, #masthead, #guide, #page-manager, ytd-watch-flexy, #movie_player { touch-action: pan-x pan-y pinch-zoom !important; }',
        '.ytp-progress-bar, .ytp-progress-bar *, .ytp-scrubber-container, [role="slider"], input[type="range"] { touch-action: none !important; }',
        'html, body { overflow-x: auto !important; overflow-y: auto !important; }'
      ].join('\n');
      document.head.appendChild(st);
    }
    if (!window.__flowboxViewportObs && window.MutationObserver) {
      window.__flowboxViewportObs = new MutationObserver(applyViewport);
      window.__flowboxViewportObs.observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
    }
  } catch(e){}
})();
"""

internal const val MOBILE_VIEWPORT_RESET_JS = """
(function(){
  try {
    if (window.__flowboxViewportObs) {
      window.__flowboxViewportObs.disconnect();
      window.__flowboxViewportObs = null;
    }
    var st = document.getElementById('flowbox-desktop-zoom-css');
    if (st && st.parentNode) st.parentNode.removeChild(st);
    var m = document.querySelector('meta[name="viewport"]');
    if (m) {
      delete m.dataset.flowboxInit;
      m.setAttribute('content', 'width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes');
    }
  } catch(e){}
})();
"""

// Injected for general (non-YouTube, non-Google-auth) sites in MOBILE mode.
// Forces a device-width viewport with an explicit minimum-scale so responsive
// breakpoints fire correctly, and automatically scales down initial-scale if
// large phone text/display zoom causes horizontal overflow.
internal const val GENERAL_MOBILE_VIEWPORT_JS = """
(function(){
  try {
    if (!document || !document.head) return;
    if (!window.__fbPinchListenerInstalled) {
      window.__fbPinchListenerInstalled = true;
      window.addEventListener('touchstart', function(ev) {
        if (ev && ev.touches && ev.touches.length >= 2) {
          window.__fbUserPinched = true;
        }
      }, { passive: true, capture: true });
    }

    var BASE_VIEWPORT = 'width=device-width, initial-scale=1.0, minimum-scale=0.25, maximum-scale=5.0, user-scalable=yes';
    var applyViewportContent = function(content) {
      var m = document.querySelector('meta[name="viewport"]');
      if (!m) {
        m = document.createElement('meta');
        m.name = 'viewport';
        document.head.appendChild(m);
      }
      if ((m.getAttribute('content') || '') !== content) {
        m.setAttribute('content', content);
      }
    };

    var fitOverflowingPage = function() {
      try {
        if (window.__fbUserPinched) return;
        var m = document.querySelector('meta[name="viewport"]');
        var viewW = (document.documentElement && document.documentElement.clientWidth) || window.innerWidth || 0;
        var docW = Math.max(
          document.documentElement ? document.documentElement.scrollWidth : 0,
          document.body ? document.body.scrollWidth : 0
        );
        if (viewW > 0 && docW > viewW + 6) {
          var fitScale = Math.max(0.25, Math.min(1.0, (viewW / docW) * 0.985));
          var desired = 'width=device-width, initial-scale=' + fitScale.toFixed(3) + ', minimum-scale=0.25, maximum-scale=5.0, user-scalable=yes';
          if (!m || (m.getAttribute('content') || '') !== desired) {
            applyViewportContent(desired);
          }
        } else if (!m) {
          applyViewportContent(BASE_VIEWPORT);
        }
      } catch(e){}
    };

    var applyViewport = function() {
      var m = document.querySelector('meta[name="viewport"]');
      var cur = m ? (m.getAttribute('content') || '') : '';
      if (!m ||
          cur.indexOf('user-scalable=no') !== -1 ||
          cur.indexOf('maximum-scale=1') !== -1 ||
          cur.indexOf('width=device-width') === -1) {
        applyViewportContent(BASE_VIEWPORT);
      }
      fitOverflowingPage();
    };

    applyViewport();
    if (!window.__fbViewportFitTimers) {
      window.__fbViewportFitTimers = true;
      setTimeout(fitOverflowingPage, 250);
      setTimeout(fitOverflowingPage, 900);
      window.addEventListener('load', function() {
        setTimeout(fitOverflowingPage, 150);
      });
      window.addEventListener('orientationchange', function() {
        window.__fbUserPinched = false;
        setTimeout(fitOverflowingPage, 250);
      });
    }

    if (!document.getElementById('flowbox-mobile-zoom-css')) {
      var st = document.createElement('style');
      st.id = 'flowbox-mobile-zoom-css';
      st.textContent = 'html, body { touch-action: pan-x pan-y pinch-zoom !important; }';
      document.head.appendChild(st);
    }
    if (!window.__flowboxMobileViewportObs && window.MutationObserver) {
      window.__flowboxMobileViewportObs = new MutationObserver(function() {
        var m = document.querySelector('meta[name="viewport"]');
        var cur = m ? (m.getAttribute('content') || '') : '';
        if (cur.indexOf('user-scalable=no') !== -1 ||
            cur.indexOf('maximum-scale=1') !== -1 ||
            cur.indexOf('width=device-width') === -1) {
          applyViewport();
        }
      });
      window.__flowboxMobileViewportObs.observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
    }
  } catch(e){}
})();
"""

/**
 * Cross-frame / Shadow-DOM video control bridge.
 * Injected into main frame and sub-iframes so playback speed, seek, fill-mode,
 * sleep-on-end, and fullscreen work even when videos live inside iframes or Shadow DOM.
 */
internal const val VIDEO_CONTROL_BRIDGE_JS = """
(function(){
  try {
    if (window.__fbVideoBridgeInstalled) return;
    window.__fbVideoBridgeInstalled = true;

    function collectVideosDeep(root, out, depth) {
      if (!root || depth > 5) return;
      try {
        var direct = root.querySelectorAll ? root.querySelectorAll('video') : [];
        for (var i = 0; i < direct.length; i++) out.push(direct[i]);
        var all = root.querySelectorAll ? root.querySelectorAll('*') : [];
        var limit = Math.min(all.length, 600);
        for (var j = 0; j < limit; j++) {
          var el = all[j];
          if (el.shadowRoot) collectVideosDeep(el.shadowRoot, out, depth + 1);
          if (el.tagName === 'IFRAME') {
            try {
              var doc = el.contentDocument;
              if (doc) collectVideosDeep(doc, out, depth + 1);
            } catch(e){}
          }
        }
      } catch(e){}
    }

    window.__fbFindAllVideos = function() {
      var list = [];
      collectVideosDeep(document, list, 0);
      return list;
    };

    window.__fbFindBestVideo = function() {
      var vids = window.__fbFindAllVideos();
      if (!vids.length) return null;
      var best = null;
      var bestScore = -1;
      for (var i = 0; i < vids.length; i++) {
        var v = vids[i];
        var rect;
        try { rect = v.getBoundingClientRect(); } catch(e) { rect = { width: 0, height: 0 }; }
        var area = Math.max(0, rect.width) * Math.max(0, rect.height);
        var score = (!v.paused && !v.ended ? 10000000 : 0) +
          (v.readyState > 0 ? 100000 : 0) +
          (isFinite(v.duration) && v.duration > 0 ? 10000 : 0) +
          area;
        if (score > bestScore) { bestScore = score; best = v; }
      }
      return best;
    };

    function broadcastToIframes(cmd) {
      try {
        var frames = document.querySelectorAll('iframe');
        for (var i = 0; i < frames.length; i++) {
          try {
            if (frames[i].contentWindow) {
              frames[i].contentWindow.postMessage({ __fbVideoCmd: cmd }, '*');
            }
          } catch(e){}
        }
      } catch(e){}
    }

    function applyLocalCmd(cmd) {
      if (!cmd || !cmd.type) return null;
      var best = window.__fbFindBestVideo();
      var vids = window.__fbFindAllVideos();
      if (cmd.type === 'rate') {
        for (var i = 0; i < vids.length; i++) {
          try { vids[i].playbackRate = cmd.rate; } catch(e){}
        }
        return best ? best.playbackRate : null;
      }
      if (cmd.type === 'seekAbs' && best) {
        var dAbs = isFinite(best.duration) ? best.duration : cmd.time;
        best.currentTime = Math.max(0, Math.min(dAbs, cmd.time));
        return best.currentTime;
      }
      if (cmd.type === 'seekRel' && best) {
        var dRel = isFinite(best.duration) ? best.duration : ((best.currentTime || 0) + 600);
        best.currentTime = Math.max(0, Math.min(dRel, (best.currentTime || 0) + cmd.delta));
        return best.currentTime;
      }
      if (cmd.type === 'fill') {
        var mode = cmd.fill ? 'cover' : 'contain';
        for (var f = 0; f < vids.length; f++) {
          try { vids[f].style.objectFit = mode; } catch(e){}
        }
        return mode;
      }
      if (cmd.type === 'queryMetrics' && best) {
        var payload = (best.currentTime || 0) + '|' + (best.duration || 0) + '|' + (best.playbackRate || 1);
        try {
          if (window.top && window.top !== window) {
            window.top.postMessage({ __fbVideoMetrics: payload }, '*');
          }
        } catch(e){}
        return payload;
      }
      if (cmd.type === 'fullscreen' && best) {
        var container = best.closest && best.closest('.bpx-player-video-area, .bilibili-player-video-wrap, .html5-video-player, .dplayer, .plyr, .video-js, [class*="player"], [id*="player"]') || best;
        if (best.paused && best.readyState >= 1) {
          try { best.play().catch(function(){}); } catch(e){}
        }
        if (typeof best.requestFullscreen === 'function') {
          best.requestFullscreen().catch(function(){
            if (typeof best.webkitEnterFullscreen === 'function') best.webkitEnterFullscreen();
          });
          return 'ok';
        }
        if (typeof container.requestFullscreen === 'function') {
          container.requestFullscreen().catch(function(){});
          return 'ok';
        }
        if (typeof best.webkitRequestFullscreen === 'function') { best.webkitRequestFullscreen(); return 'ok'; }
        if (typeof best.webkitEnterFullscreen === 'function') { best.webkitEnterFullscreen(); return 'ok'; }
        if (typeof container.webkitRequestFullscreen === 'function') { container.webkitRequestFullscreen(); return 'ok'; }
        return 'unsupported';
      }
      return null;
    }

    window.__fbDispatchVideoCmd = function(cmd) {
      var res = applyLocalCmd(cmd);
      broadcastToIframes(cmd);
      return res;
    };

    window.addEventListener('message', function(ev) {
      var data = ev && ev.data;
      if (!data || typeof data !== 'object') return;
      if (data.__fbVideoCmd) {
        applyLocalCmd(data.__fbVideoCmd);
        broadcastToIframes(data.__fbVideoCmd);
      } else if (data.__fbVideoMetrics && window === window.top) {
        window.__fbCachedRemoteMetrics = data.__fbVideoMetrics;
      }
    });
  } catch(e){}
})();
"""

internal const val FULLSCREEN_EXIT_LAYOUT_FIX_JS = """
(function(){
  try {
    if (window.scrollX !== 0) window.scrollTo(0, window.scrollY || 0);
    if (document.documentElement) {
      document.documentElement.scrollLeft = 0;
      document.documentElement.style.marginLeft = '0px';
      document.documentElement.style.left = '0px';
    }
    if (document.body) {
      document.body.scrollLeft = 0;
      document.body.style.marginLeft = '0px';
      document.body.style.left = '0px';
    }
    if (window.innerHeight >= window.innerWidth && document.head) {
      var styleId = 'flowbox-portrait-safearea-fix';
      var st = document.getElementById(styleId);
      if (!st) {
        st = document.createElement('style');
        st.id = styleId;
        st.textContent = '@media (orientation: portrait) { html, body, ytm-app, ytm-mobile-topbar-renderer, #player-container-id, .player-container { margin-left: 0 !important; padding-left: 0 !important; left: 0 !important; right: 0 !important; max-width: 100vw !important; box-sizing: border-box !important; } }';
        document.head.appendChild(st);
      }
    }
    window.dispatchEvent(new Event('resize'));
    window.dispatchEvent(new Event('orientationchange'));
  } catch(e){}
})();
"""

internal const val YOUTUBE_IMMERSIVE_CLEANUP_JS = """
(function(){
  if (!document || !document.head) return;
  var styleId = 'flowbox-yt-immersive-style';
  var css = [
    'ytm-pivot-bar-renderer, ytm-bottom-bar-renderer, #pivot-bar, .pivot-bar-renderer { display: none !important; height: 0 !important; }',
    'ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer, ytm-promoted-sparkles-web-renderer, ytm-app-banner-renderer, .upsell-dialog-wiz, .open-app-button, a[href*="get_app"] { display: none !important; }',
    'ytm-app, body { padding-bottom: 10px !important; }'
  ].join('\n');
  var existing = document.getElementById(styleId);
  if (!existing) {
    var st = document.createElement('style');
    st.id = styleId;
    st.textContent = css;
    document.head.appendChild(st);
  }
  var hideNodes = function() {
    var selectors = ['ytm-pivot-bar-renderer', 'ytm-bottom-bar-renderer', 'ytm-upsell-dialog-renderer', 'ytm-mealbar-promo-renderer'];
    for (var i = 0; i < selectors.length; i++) {
      var list = document.querySelectorAll(selectors[i]);
      for (var j = 0; j < list.length; j++) {
        list[j].style.setProperty('display', 'none', 'important');
      }
    }
  };
  hideNodes();
  if (!window.__flowboxYtImmersiveObs && document.body && window.MutationObserver) {
    window.__flowboxYtImmersiveObs = new MutationObserver(hideNodes);
    window.__flowboxYtImmersiveObs.observe(document.body, { childList: true, subtree: true });
  }
})();
"""

internal const val YOUTUBE_HIGH_QUALITY_JS = """
(function(){
  try {
    var exp = Date.now() + 2592000000;
    var payload = JSON.stringify({ data: 'hd1080', expiration: exp, creation: Date.now() });
    if (window.localStorage && localStorage.getItem('yt-player-quality') !== payload) {
      localStorage.setItem('yt-player-quality', payload);
    }
  } catch(e){}
  function applyBestQuality() {
    try {
      var p = document.getElementById('movie_player');
      if (!p) return;
      var levels = (typeof p.getAvailableQualityLevels === 'function') ? p.getAvailableQualityLevels() : null;
      if (!levels || !levels.length) return;
      var vid = (typeof p.getVideoData === 'function' && p.getVideoData()) ? p.getVideoData().video_id : location.href;
      if (window.__flowboxQualityVid === vid) return;
      var preferred = null;
      var order = ['hd1080', 'hd720'];
      for (var i = 0; i < order.length; i++) {
        if (levels.indexOf(order[i]) !== -1) {
          preferred = order[i];
          break;
        }
      }
      if (!preferred) preferred = levels[0];
      if (preferred) {
        if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(preferred, preferred);
        if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(preferred);
        window.__flowboxQualityVid = vid;
      }
    } catch(e){}
  }
  applyBestQuality();
  if (!window.__flowboxQualityHooked) {
    window.__flowboxQualityHooked = true;
    document.addEventListener('playing', applyBestQuality, true);
    document.addEventListener('loadedmetadata', applyBestQuality, true);
    setTimeout(applyBestQuality, 650);
    setTimeout(applyBestQuality, 1600);
  }
})();
"""

internal const val PAUSE_WEB_MEDIA_JS = """
(function(){
  try {
    var list = document.querySelectorAll('video, audio');
    for (var i = 0; i < list.length; i++) {
      if (!list[i].paused) list[i].pause();
    }
  } catch(e){}
})();
"""

internal fun pauseWebViewMedia(webView: WebView?) {
    webView?.evaluateJavascript(PAUSE_WEB_MEDIA_JS, null)
}

internal class FlowBoxAdBlockJsBridge(
    private val adBlockEnabledRef: AtomicBoolean,
    private val onBlocked: (Int) -> Unit,
) {
    @JavascriptInterface
    fun isEnabled(): Boolean = adBlockEnabledRef.get()

    @JavascriptInterface
    fun reportBlocked(count: Int) {
        if (count > 0 && adBlockEnabledRef.get()) {
            onBlocked(count.coerceAtMost(20))
        }
    }
}

internal class BackgroundAudioWebView(context: Context) : WebView(context) {
    @Volatile
    var keepAliveInBackground: Boolean = true

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if ((ev?.pointerCount ?: 0) >= 2) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Exiting landscape fullscreen back to portrait can leave stale safe-area-inset-left or scrollX
        if (oldw > oldh && w > 0 && h > w) {
            post {
                scrollTo(0, scrollY)
                ViewCompat.requestApplyInsets(this)
                evaluateJavascript(FULLSCREEN_EXIT_LAYOUT_FIX_JS, null)
            }
            postDelayed({
                scrollTo(0, scrollY)
                ViewCompat.requestApplyInsets(this)
                requestLayout()
                evaluateJavascript(FULLSCREEN_EXIT_LAYOUT_FIX_JS, null)
            }, 220L)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (visibility != View.VISIBLE && keepAliveInBackground) {
            super.onWindowVisibilityChanged(View.VISIBLE)
            return
        }
        super.onWindowVisibilityChanged(visibility)
    }
}

internal enum class WebPlaylistMode(val label: String, val jsKey: String) {
    SEQUENTIAL("順序連播", "sequential"),
    LIST_LOOP("清單循環", "list_loop"),
    SINGLE_LOOP("單曲循環", "single_loop"),
    SHUFFLE("隨機播放", "shuffle");

    fun next(): WebPlaylistMode = when (this) {
        SEQUENTIAL -> LIST_LOOP
        LIST_LOOP -> SINGLE_LOOP
        SINGLE_LOOP -> SHUFFLE
        SHUFFLE -> SEQUENTIAL
    }
}

internal enum class WebSleepTimerOption(val label: String, val minutes: Int) {
    OFF("關閉", 0),
    MIN_15("15分", 15),
    MIN_30("30分", 30),
    MIN_60("60分", 60),
    END_OF_VIDEO("播完本片", -1);

    fun next(): WebSleepTimerOption = when (this) {
        OFF -> MIN_15
        MIN_15 -> MIN_30
        MIN_30 -> MIN_60
        MIN_60 -> END_OF_VIDEO
        END_OF_VIDEO -> OFF
    }
}

internal object YouTubePlaylistScript {
    const val REQUEST_ACTIVE_VIDEO_FULLSCREEN_JS: String = """
        (function(){
          try {
            if (window.__fbDispatchVideoCmd) {
              var dispatched = window.__fbDispatchVideoCmd({ type: 'fullscreen' });
              if (dispatched === 'ok') return 'ok';
            }
            var vids = Array.prototype.slice.call(document.querySelectorAll('video'));
            if (!vids.length) {
              var hasIframe = document.querySelectorAll('iframe').length > 0;
              return hasIframe ? 'ok' : 'none';
            }
            var best = null;
            var bestScore = -1;
            for (var i = 0; i < vids.length; i++) {
              var v = vids[i];
              var rect = v.getBoundingClientRect();
              var area = Math.max(0, rect.width) * Math.max(0, rect.height);
              var score = (!v.paused && !v.ended ? 10000000 : 0) + (v.readyState > 0 ? 100000 : 0) + area;
              if (score > bestScore) { bestScore = score; best = v; }
            }
            if (!best) return 'none';
            var container = best.closest('.bpx-player-video-area, .bilibili-player-video-wrap, .html5-video-player, .dplayer, .plyr, .video-js, [class*="player"], [id*="player"]') || best;
            if (best.paused && best.readyState >= 1) {
              try { best.play().catch(function(){}); } catch(e){}
            }
            if (typeof best.requestFullscreen === 'function') {
              best.requestFullscreen().catch(function(){
                if (typeof best.webkitEnterFullscreen === 'function') best.webkitEnterFullscreen();
              });
              return 'ok';
            }
            if (typeof container.requestFullscreen === 'function') {
              container.requestFullscreen().catch(function(){});
              return 'ok';
            }
            if (typeof best.webkitRequestFullscreen === 'function') { best.webkitRequestFullscreen(); return 'ok'; }
            if (typeof best.webkitEnterFullscreen === 'function') { best.webkitEnterFullscreen(); return 'ok'; }
            if (typeof container.webkitRequestFullscreen === 'function') { container.webkitRequestFullscreen(); return 'ok'; }
            return 'unsupported';
          } catch(e){ return 'err'; }
        })();
    """

    fun buildApplyModeJs(mode: WebPlaylistMode): String = """
        (function(){
          try {
            window.__fbPlaylistMode = '${mode.jsKey}';
            window.__fbShuffleHistory = window.__fbShuffleHistory || {};
            var allVids = document.querySelectorAll('video');
            for (var vi = 0; vi < allVids.length; vi++) {
              allVids[vi].loop = (window.__fbPlaylistMode === 'single_loop');
            }
            function clickGenericNext() {
              var nextSelectors = [
                '.ytp-next-button',
                '.bpx-player-ctrl-next',
                '.bilibili-player-video-btn-next',
                'a[rel="next"]',
                '[class*="next-ep"]:not([disabled])',
                '[aria-label*="下一集"]:not([disabled])',
                '[aria-label*="下一話"]:not([disabled])',
                '[aria-label*="Next"]:not([disabled])'
              ];
              for (var ns = 0; ns < nextSelectors.length; ns++) {
                var btn = document.querySelector(nextSelectors[ns]);
                if (btn && !btn.disabled && btn.getAttribute('aria-disabled') !== 'true') {
                  btn.click();
                  return true;
                }
              }
              return false;
            }
            function extractVid(href) {
              if (!href) return '';
              var m = href.match(/[?&]v=([^&]+)/);
              return m ? m[1] : href;
            }
            function collectCandidates() {
              var selectors = [
                'ytm-playlist-panel-video-renderer a[href*="watch?v="]',
                'ytd-playlist-panel-video-renderer a#wc-endpoint',
                'ytd-playlist-panel-video-renderer a[href*="watch?v="]',
                'ytm-playlist-video-renderer a[href*="watch?v="]',
                'ytd-playlist-video-renderer a#video-title',
                'ytm-compact-video-renderer a[href*="watch?v="]',
                '#related a[href*="watch?v="]'
              ];
              var seen = {};
              var items = [];
              for (var s = 0; s < selectors.length; s++) {
                var nodes = document.querySelectorAll(selectors[s]);
                if (!nodes || !nodes.length) continue;
                var isPlaylist = s < 5;
                for (var i = 0; i < nodes.length; i++) {
                  var a = nodes[i];
                  var href = a && a.href;
                  var vid = extractVid(href);
                  if (vid && !seen[vid]) {
                    seen[vid] = true;
                    items.push({ el: a, href: href, vid: vid, isPlaylist: isPlaylist });
                  }
                }
                if (isPlaylist && items.length > 1) break;
              }
              return items;
            }
            window.__fbAdvancePlaylist = function(manualTrigger) {
              var mode = window.__fbPlaylistMode || 'sequential';
              if (mode === 'single_loop' && !manualTrigger) {
                var curV = document.querySelector('video');
                if (curV) {
                  curV.currentTime = 0;
                  curV.play().catch(function(){});
                }
                return true;
              }
              var curVid = extractVid(location.href);
              if (curVid) window.__fbShuffleHistory[curVid] = true;
              var list = collectCandidates();
              if (!list.length) {
                return clickGenericNext();
              }
              var curIdx = -1;
              for (var i = 0; i < list.length; i++) {
                if (list[i].vid === curVid) { curIdx = i; break; }
              }
              var chosen = null;
              if (mode === 'shuffle') {
                var pool = [];
                for (var j = 0; j < list.length; j++) {
                  if (list[j].vid !== curVid && !window.__fbShuffleHistory[list[j].vid]) {
                    pool.push(list[j]);
                  }
                }
                if (!pool.length) {
                  window.__fbShuffleHistory = {};
                  if (curVid) window.__fbShuffleHistory[curVid] = true;
                  for (var k = 0; k < list.length; k++) {
                    if (list[k].vid !== curVid) pool.push(list[k]);
                  }
                }
                if (!pool.length) pool = list;
                chosen = pool[Math.floor(Math.random() * pool.length)];
              } else if (mode === 'list_loop') {
                if (curIdx >= 0 && curIdx + 1 < list.length) {
                  chosen = list[curIdx + 1];
                } else if (curIdx === list.length - 1) {
                  chosen = list[0];
                } else {
                  if (clickGenericNext()) return true;
                  chosen = list[0];
                }
              } else {
                if (curIdx >= 0 && curIdx + 1 < list.length) {
                  chosen = list[curIdx + 1];
                } else {
                  if (clickGenericNext()) return true;
                  if (list.length > 0 && list[0].vid !== curVid) chosen = list[0];
                }
              }
              if (chosen) {
                if (chosen.vid) window.__fbShuffleHistory[chosen.vid] = true;
                try { chosen.el.click(); } catch(e) { location.href = chosen.href; }
                return true;
              }
              return false;
            };
            if (!document.__fbPlaylistEndedHooked) {
              document.__fbPlaylistEndedHooked = true;
              document.addEventListener('ended', function(ev) {
                var t = ev && ev.target;
                if (!t || t.tagName !== 'VIDEO') return;
                if (window.__fbSleepEndOfVideo) {
                  window.__fbSleepEndOfVideo = false;
                  try { t.pause(); } catch(e){}
                  return;
                }
                if (window.__fbPlaylistMode === 'single_loop') {
                  try {
                    t.loop = true;
                    t.currentTime = 0;
                    t.play().catch(function(){});
                  } catch(e){}
                  return;
                }
                if (window.__fbPlaylistMode === 'shuffle' || window.__fbPlaylistMode === 'list_loop') {
                  var endedHref = location.href;
                  setTimeout(function() {
                    if (location.href === endedHref) {
                      window.__fbAdvancePlaylist && window.__fbAdvancePlaylist(false);
                    }
                  }, 180);
                }
              }, true);
            }
          } catch(e){}
        })();
    """.trimIndent()
}

private enum class FullscreenDragMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK,
    PINCH_ZOOM,
    DISMISS_DOWN,
}

private fun formatSecondsClock(seconds: Double): String {
    val totalSec = seconds.coerceAtLeast(0.0).toLong()
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

internal class CustomVideoFullscreenState(
    private val activityProvider: () -> Activity?,
    private val webViewProvider: () -> WebView? = { null },
    private val isDesktopModeProvider: () -> Boolean = { false },
    private val playlistModeProvider: () -> WebPlaylistMode = { WebPlaylistMode.SEQUENTIAL },
    private val onPlaylistModeChanged: (WebPlaylistMode) -> Unit = {},
    private val onDownloadCurrentVideo: (() -> Unit)? = null,
    private val onFullscreenChanged: (Boolean) -> Unit = {},
) {
    var customFullscreenView by mutableStateOf<View?>(null)
        private set
    private var customFullscreenContainer: FullscreenGestureContainer? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var savedOrientation: Int? = null
    private var savedCutoutMode: Int? = null
    private var savedWindowBrightness: Float? = null
    private var wasPortraitBeforeFullscreen: Boolean = true

    val isActive: Boolean
        get() = customFullscreenView != null

    fun exit() {
        val cb = customViewCallback
        val videoView = customFullscreenView
        val container = customFullscreenContainer
        val prevOrientation = savedOrientation
        val prevCutout = savedCutoutMode
        val prevBrightness = savedWindowBrightness
        val wasPortrait = wasPortraitBeforeFullscreen
        customViewCallback = null
        customFullscreenView = null
        customFullscreenContainer = null
        savedOrientation = null
        savedCutoutMode = null
        savedWindowBrightness = null
        wasPortraitBeforeFullscreen = true

        container?.cleanup()
        runCatching {
            if (videoView != null && container != null) {
                container.removeView(videoView)
            }
            (container?.parent as? ViewGroup)?.removeView(container)
        }

        val act = activityProvider()
        if (act != null) {
            act.window.attributes = act.window.attributes.apply {
                if (prevCutout != null) {
                    layoutInDisplayCutoutMode = prevCutout
                }
                screenBrightness = prevBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            WindowInsetsControllerCompat(act.window, act.window.decorView).show(WindowInsetsCompat.Type.systemBars())
            if (wasPortrait && (prevOrientation == null || prevOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                act.window.decorView.postDelayed({
                    runCatching {
                        if (!isActive) {
                            act.requestedOrientation = prevOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }
                    }
                }, 550L)
            } else {
                act.requestedOrientation = prevOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            ViewCompat.requestApplyInsets(act.window.decorView)
        }

        runCatching { cb?.onCustomViewHidden() }
        onFullscreenChanged(false)

        val settleNormalization = Runnable {
            act?.let { ViewCompat.requestApplyInsets(it.window.decorView) }
            val wv = webViewProvider() ?: return@Runnable
            wv.scrollTo(0, wv.scrollY)
            ViewCompat.requestApplyInsets(wv)
            wv.requestLayout()
            wv.invalidate()
            if (isDesktopModeProvider()) {
                wv.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
            } else {
                wv.evaluateJavascript(MOBILE_VIEWPORT_RESET_JS, null)
            }
            wv.evaluateJavascript(FULLSCREEN_EXIT_LAYOUT_FIX_JS, null)
        }
        val anchor = webViewProvider() ?: act?.window?.decorView
        anchor?.post(settleNormalization)
        anchor?.postDelayed(settleNormalization, 180L)
        anchor?.postDelayed(settleNormalization, 420L)
        anchor?.postDelayed(settleNormalization, 700L)
    }

    fun enter(view: View, callback: WebChromeClient.CustomViewCallback?) {
        if (customFullscreenView != null) {
            runCatching { callback?.onCustomViewHidden() }
            return
        }
        val act = activityProvider()
        val decor = act?.window?.decorView as? ViewGroup
        if (act == null || decor == null) {
            runCatching { callback?.onCustomViewHidden() }
            return
        }
        wasPortraitBeforeFullscreen =
            act.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        savedOrientation = act.requestedOrientation
        savedCutoutMode = act.window.attributes.layoutInDisplayCutoutMode
        savedWindowBrightness = act.window.attributes.screenBrightness
        act.window.attributes = act.window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        WindowInsetsControllerCompat(act.window, decor).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        (view.parent as? ViewGroup)?.removeView(view)
        val container = FullscreenGestureContainer(
            activity = act,
            webViewProvider = webViewProvider,
            initialPlaylistMode = playlistModeProvider(),
            onPlaylistModeChanged = onPlaylistModeChanged,
            onDownloadClick = if (onDownloadCurrentVideo != null) {
                {
                    exit()
                    onDownloadCurrentVideo.invoke()
                }
            } else {
                null
            },
            onExitClick = { exit() },
        ).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(
                view,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
            setVideoContentView(view)
        }
        decor.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        customViewCallback = callback
        customFullscreenContainer = container
        customFullscreenView = view
        onFullscreenChanged(true)
    }
}

private class FullscreenGestureContainer(
    private val activity: Activity,
    private val webViewProvider: () -> WebView?,
    initialPlaylistMode: WebPlaylistMode = WebPlaylistMode.SEQUENTIAL,
    private val onPlaylistModeChanged: (WebPlaylistMode) -> Unit = {},
    private val onDownloadClick: (() -> Unit)?,
    private val onExitClick: () -> Unit,
) : FrameLayout(activity) {

    private val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val viewConfig = ViewConfiguration.get(activity)
    private val touchSlop = viewConfig.scaledTouchSlop.toFloat()
    private val doubleTapSlop = viewConfig.scaledDoubleTapSlop.toFloat()

    private val interactiveBounds = mutableMapOf<String, Rect>()
    private var videoHostView: View? = null

    private var dragMode by mutableStateOf(FullscreenDragMode.NONE)
    private var brightnessFraction by mutableFloatStateOf(resolveInitialBrightnessFraction())
    private var volumeFraction by mutableFloatStateOf(resolveInitialVolumeFraction())
    private var isScreenLocked by mutableStateOf(false)
    private var showLockChipWhenLocked by mutableStateOf(true)
    private var hudControlsVisible by mutableStateOf(true)
    private var toolbarExpanded by mutableStateOf(false)
    private var selectedSpeed by mutableFloatStateOf(1.0f)
    private var temp2xActive by mutableStateOf(false)
    private var fillVideoMode by mutableStateOf(false)
    private var doubleTapJumpSeconds by mutableIntStateOf(10)
    private var isPortraitFullscreen by mutableStateOf(false)
    private var playlistMode by mutableStateOf(initialPlaylistMode)
    private var sleepTimerOption by mutableStateOf(WebSleepTimerOption.OFF)
    private var sleepRemainingSec by mutableIntStateOf(0)
    private var pinchScale by mutableFloatStateOf(1.0f)
    private var panX by mutableFloatStateOf(0f)
    private var panY by mutableFloatStateOf(0f)
    private var isTakingScreenshot by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(
        (activity as? ComponentActivity)?.isInPictureInPictureMode == true,
    )

    private var cachedVideoTimeSec by mutableStateOf(0.0)
    private var cachedVideoDurationSec by mutableStateOf(0.0)
    private var seekPreviewSec by mutableStateOf(0.0)
    private var seekDeltaSec by mutableStateOf(0.0)
    private var doubleTapBannerText by mutableStateOf<String?>(null)
    private var doubleTapBannerNonce by mutableLongStateOf(0L)
    private var overlayToastText by mutableStateOf<String?>(null)
    private var dismissDragDistancePx by mutableFloatStateOf(0f)
    private val dismissThresholdPx = (72f * activity.resources.displayMetrics.density).coerceAtLeast(120f)

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var touchStartedOnHud = false
    private var isMultiTouch = false
    private var pinchStartSpan = 0f
    private var pinchStartScale = 1f
    private var lastPinchFocusX = 0f
    private var lastPinchFocusY = 0f
    private var lastTapUpMs = 0L
    private var lastTapUpX = 0f
    private var lastTapUpY = 0f
    private var pendingDoubleTapDirection = 0

    private val enteredFullscreenAtMs = System.currentTimeMillis()
    private var hasSeenLandscapeSensor = false
    private var pendingPortraitExit = false
    private val autoExitPortraitRunnable = Runnable {
        if (pendingPortraitExit && !isScreenLocked && !isPortraitFullscreen && !isInPipMode) {
            pendingPortraitExit = false
            onExitClick()
        }
    }
    private val orientationListener = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            if (isScreenLocked || isPortraitFullscreen || isInPipMode) {
                if (pendingPortraitExit) {
                    pendingPortraitExit = false
                    mainHandler.removeCallbacks(autoExitPortraitRunnable)
                }
                return
            }
            val isLandscapeAngle = orientation in 60..120 || orientation in 240..300
            val isPortraitUpright = orientation <= 25 || orientation >= 335
            when {
                isLandscapeAngle -> {
                    hasSeenLandscapeSensor = true
                    if (pendingPortraitExit) {
                        pendingPortraitExit = false
                        mainHandler.removeCallbacks(autoExitPortraitRunnable)
                    }
                }
                isPortraitUpright &&
                    hasSeenLandscapeSensor &&
                    System.currentTimeMillis() - enteredFullscreenAtMs >= 900L -> {
                    if (!pendingPortraitExit) {
                        pendingPortraitExit = true
                        mainHandler.postDelayed(autoExitPortraitRunnable, 320L)
                    }
                }
            }
        }
    }

    private val pipSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
        isInPipMode = info.isInPictureInPictureMode
        if (info.isInPictureInPictureMode) {
            toolbarExpanded = false
            hudControlsVisible = false
            interactiveBounds.clear()
        } else {
            hudControlsVisible = true
            scheduleHudAutoHide()
        }
    }

    private val longPressRunnable = Runnable {
        if (!isScreenLocked && dragMode == FullscreenDragMode.NONE && !touchStartedOnHud && !isMultiTouch) {
            temp2xActive = true
            setWebVideoPlaybackRate(2.0f)
        }
    }

    private val hideDoubleTapBannerRunnable = Runnable {
        doubleTapBannerText = null
    }

    private val hideOverlayToastRunnable = Runnable {
        overlayToastText = null
    }

    private val hideLockChipRunnable = Runnable {
        if (isScreenLocked) {
            showLockChipWhenLocked = false
        }
    }

    private val hideHudToolbarRunnable = Runnable {
        if (!toolbarExpanded && !isScreenLocked && !isTakingScreenshot && !isInPipMode) {
            hudControlsVisible = false
            interactiveBounds.clear()
        }
    }

    private val sleepTickRunnable = object : Runnable {
        override fun run() {
            val opt = sleepTimerOption
            if (opt == WebSleepTimerOption.OFF) {
                sleepRemainingSec = 0
                return
            }
            if (opt == WebSleepTimerOption.END_OF_VIDEO) {
                mainHandler.postDelayed(this, 1_000L)
                return
            }
            if (sleepRemainingSec <= 1) {
                sleepTimerOption = WebSleepTimerOption.OFF
                sleepRemainingSec = 0
                pauseWebViewMedia(webViewProvider())
                showOverlayToast("睡眠定時已到，已自動暫停播放")
            } else {
                sleepRemainingSec -= 1
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    init {
        val overlayCompose = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                FullscreenHudAndToolbarOverlay()
            }
        }
        addView(
            overlayCompose,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        (activity as? ComponentActivity)?.addOnPictureInPictureModeChangedListener(pipListener)
        runCatching {
            if (orientationListener.canDetectOrientation()) {
                orientationListener.enable()
            }
        }
        applyPlaylistMode(initialPlaylistMode, showFeedback = false)
        syncWebVideoMetrics()
        scheduleHudAutoHide()
    }

    fun setVideoContentView(view: View) {
        videoHostView = view
    }

    fun cleanup() {
        runCatching { orientationListener.disable() }
        mainHandler.removeCallbacksAndMessages(null)
        (activity as? ComponentActivity)?.removeOnPictureInPictureModeChangedListener(pipListener)
        runCatching {
            webViewProvider()?.evaluateJavascript("window.__fbSleepEndOfVideo=false;", null)
        }
        if (temp2xActive) {
            setWebVideoPlaybackRate(selectedSpeed)
            temp2xActive = false
        }
    }

    private fun scheduleHudAutoHide() {
        mainHandler.removeCallbacks(hideHudToolbarRunnable)
        if (!toolbarExpanded && !isScreenLocked && !isTakingScreenshot && !isInPipMode) {
            mainHandler.postDelayed(hideHudToolbarRunnable, 3_000L)
        }
    }

    private fun showOverlayToast(message: String) {
        overlayToastText = message
        mainHandler.removeCallbacks(hideOverlayToastRunnable)
        mainHandler.postDelayed(hideOverlayToastRunnable, 2_200L)
    }

    private fun applyVideoTransform() {
        val target = videoHostView ?: return
        target.scaleX = pinchScale
        target.scaleY = pinchScale
        target.translationX = panX
        target.translationY = panY
    }

    private fun resetVideoZoom() {
        pinchScale = 1.0f
        panX = 0f
        panY = 0f
        applyVideoTransform()
    }

    private fun applyPlaylistMode(mode: WebPlaylistMode, showFeedback: Boolean = true) {
        playlistMode = mode
        webViewProvider()?.evaluateJavascript(YouTubePlaylistScript.buildApplyModeJs(mode), null)
        onPlaylistModeChanged(mode)
        if (showFeedback) {
            showOverlayToast("清單模式：${mode.label}")
        }
    }

    private fun cycleSleepTimer() {
        val next = sleepTimerOption.next()
        sleepTimerOption = next
        mainHandler.removeCallbacks(sleepTickRunnable)
        when (next) {
            WebSleepTimerOption.OFF -> {
                sleepRemainingSec = 0
                webViewProvider()?.evaluateJavascript("window.__fbSleepEndOfVideo=false;", null)
                showOverlayToast("已關閉睡眠定時")
            }
            WebSleepTimerOption.END_OF_VIDEO -> {
                sleepRemainingSec = 0
                webViewProvider()?.evaluateJavascript("window.__fbSleepEndOfVideo=true;", null)
                showOverlayToast("睡眠定時：播完本片自動暫停")
            }
            else -> {
                sleepRemainingSec = next.minutes * 60
                webViewProvider()?.evaluateJavascript("window.__fbSleepEndOfVideo=false;", null)
                mainHandler.postDelayed(sleepTickRunnable, 1_000L)
                showOverlayToast("睡眠定時：${next.label}後暫停")
            }
        }
    }

    private fun toggleOrientation() {
        val nextPortrait = !isPortraitFullscreen
        isPortraitFullscreen = nextPortrait
        activity.requestedOrientation = if (nextPortrait) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        showOverlayToast(if (nextPortrait) "已切換直立全螢幕" else "已切換橫向全螢幕")
    }

    private fun enterFullscreenPip() {
        if (!pipSupported) {
            showOverlayToast("裝置不支援子母畫面")
            return
        }
        toolbarExpanded = false
        hudControlsVisible = false
        interactiveBounds.clear()
        runCatching {
            val builder = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(false)
            }
            val rect = android.graphics.Rect()
            val target = videoHostView ?: this
            if (target.getGlobalVisibleRect(rect) && !rect.isEmpty) {
                builder.setSourceRectHint(rect)
            }
            activity.enterPictureInPictureMode(builder.build())
        }.onFailure {
            hudControlsVisible = true
            showOverlayToast("無法開啟子母畫面")
        }
    }

    private fun captureCleanScreenshot() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) {
            showOverlayToast("目前畫面無法截圖")
            return
        }
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val srcRect = android.graphics.Rect(loc[0], loc[1], loc[0] + w, loc[1] + h)
        isTakingScreenshot = true
        mainHandler.postDelayed({
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            runCatching {
                PixelCopy.request(
                    activity.window,
                    srcRect,
                    bitmap,
                    { copyResult ->
                        isTakingScreenshot = false
                        scheduleHudAutoHide()
                        if (copyResult == PixelCopy.SUCCESS) {
                            Thread {
                                val saved = saveFullscreenScreenshotBitmap(activity.applicationContext, bitmap)
                                bitmap.recycle()
                                mainHandler.post {
                                    showOverlayToast(if (saved) "已截圖至 Pictures/FlowBox" else "截圖儲存失敗")
                                }
                            }.start()
                        } else {
                            bitmap.recycle()
                            showOverlayToast("截圖失敗（受保護內容或無法擷取）")
                        }
                    },
                    mainHandler,
                )
            }.onFailure {
                isTakingScreenshot = false
                bitmap.recycle()
                showOverlayToast("截圖失敗")
            }
        }, 70L)
    }

    private fun saveFullscreenScreenshotBitmap(ctx: Context, bitmap: Bitmap): Boolean = try {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "FlowBox_$timestamp.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FlowBox")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            val written = resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            written
        } else {
            @Suppress("DEPRECATION")
            val publicPictures = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val targetDir = File(publicPictures, "FlowBox").apply { mkdirs() }
            val targetFile = File(targetDir, fileName)
            val saved = FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (saved) {
                MediaScannerConnection.scanFile(ctx, arrayOf(targetFile.absolutePath), arrayOf("image/png"), null)
            }
            saved
        }
    } catch (_: Throwable) {
        false
    }

    private fun resolveInitialVolumeFraction(): Float {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol).coerceIn(0f, 1f)
    }

    private fun resolveInitialBrightnessFraction(): Float {
        val winB = activity.window.attributes.screenBrightness
        if (winB > 0f) return winB.coerceIn(0.01f, 1f)
        val sysB = runCatching {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrNull()
        return if (sysB != null && sysB >= 0) (sysB / 255f).coerceIn(0.01f, 1f) else 0.5f
    }

    private fun isInsideInteractiveHud(rawX: Float, rawY: Float): Boolean {
        if (isInPipMode || isTakingScreenshot) return false
        val entries = when {
            isScreenLocked -> if (showLockChipWhenLocked) listOfNotNull(interactiveBounds["unlock_pill"]) else emptyList()
            !hudControlsVisible && !toolbarExpanded -> emptyList()
            else -> buildList {
                interactiveBounds["top_pill"]?.let(::add)
                interactiveBounds["exit_pill"]?.let(::add)
                if (toolbarExpanded) interactiveBounds["expanded_bar"]?.let(::add)
            }
        }
        return entries.any { rect ->
            rawX in rect.left..rect.right && rawY in rect.top..rect.bottom
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                lastY = ev.y
                downRawX = ev.rawX
                downRawY = ev.rawY
                isMultiTouch = false
                dragMode = FullscreenDragMode.NONE
                pendingDoubleTapDirection = 0
                touchStartedOnHud = isInsideInteractiveHud(ev.rawX, ev.rawY)
                if (touchStartedOnHud) {
                    scheduleHudAutoHide()
                    return false
                }
                if (isScreenLocked) {
                    return true
                }
                syncWebVideoMetrics()
                val now = System.currentTimeMillis()
                val w = width.toFloat().coerceAtLeast(1f)
                if (now - lastTapUpMs <= 260L &&
                    hypot(ev.x - lastTapUpX, ev.y - lastTapUpY) <= doubleTapSlop &&
                    (ev.x < w * 0.35f || ev.x > w * 0.65f)
                ) {
                    pendingDoubleTapDirection = if (ev.x < w * 0.5f) -1 else 1
                    lastTapUpMs = 0L
                    return true
                }
                mainHandler.postDelayed(longPressRunnable, 420L)
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                isMultiTouch = true
                mainHandler.removeCallbacks(longPressRunnable)
                if (!isScreenLocked && !touchStartedOnHud && ev.pointerCount >= 2) {
                    val span = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1)).coerceAtLeast(10f)
                    pinchStartSpan = span
                    pinchStartScale = pinchScale
                    lastPinchFocusX = (ev.getX(0) + ev.getX(1)) * 0.5f
                    lastPinchFocusY = (ev.getY(0) + ev.getY(1)) * 0.5f
                    dragMode = FullscreenDragMode.PINCH_ZOOM
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (touchStartedOnHud || isMultiTouch) return false
                if (isScreenLocked) return true
                val dxTotal = ev.x - downX
                val dyTotal = ev.y - downY
                if (abs(dxTotal) > touchSlop || abs(dyTotal) > touchSlop) {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (temp2xActive) return false
                }
                if (abs(dxTotal) > touchSlop && abs(dxTotal) > abs(dyTotal) * 1.15f) {
                    dragMode = FullscreenDragMode.SEEK
                    seekPreviewSec = cachedVideoTimeSec
                    seekDeltaSec = 0.0
                    lastX = ev.x
                    lastY = ev.y
                    return true
                }
                if (abs(dyTotal) > touchSlop && abs(dyTotal) > abs(dxTotal) * 1.15f) {
                    val w = width.toFloat().coerceAtLeast(1f)
                    when {
                        downX < w * 0.30f -> {
                            brightnessFraction = resolveInitialBrightnessFraction()
                            dragMode = FullscreenDragMode.BRIGHTNESS
                        }
                        downX > w * 0.70f -> {
                            volumeFraction = resolveInitialVolumeFraction()
                            dragMode = FullscreenDragMode.VOLUME
                        }
                        dyTotal > 0f -> {
                            dismissDragDistancePx = dyTotal
                            dragMode = FullscreenDragMode.DISMISS_DOWN
                        }
                        else -> return false
                    }
                    lastX = ev.x
                    lastY = ev.y
                    return true
                }
                return false
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (temp2xActive) {
                    temp2xActive = false
                    setWebVideoPlaybackRate(selectedSpeed)
                }
                if (ev.actionMasked == MotionEvent.ACTION_UP &&
                    !touchStartedOnHud &&
                    !isScreenLocked &&
                    !isMultiTouch &&
                    dragMode == FullscreenDragMode.NONE &&
                    abs(ev.x - downX) <= touchSlop &&
                    abs(ev.y - downY) <= touchSlop
                ) {
                    lastTapUpMs = System.currentTimeMillis()
                    lastTapUpX = ev.x
                    lastTapUpY = ev.y
                    if (toolbarExpanded) {
                        toolbarExpanded = false
                    }
                    hudControlsVisible = !hudControlsVisible
                    if (hudControlsVisible) scheduleHudAutoHide()
                }
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (touchStartedOnHud) return super.onTouchEvent(event)
        if (isScreenLocked) {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                showLockChipWhenLocked = true
                mainHandler.removeCallbacks(hideLockChipRunnable)
                mainHandler.postDelayed(hideLockChipRunnable, 2_600L)
            }
            return true
        }
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    isMultiTouch = true
                    mainHandler.removeCallbacks(longPressRunnable)
                    pinchStartSpan = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)).coerceAtLeast(10f)
                    pinchStartScale = pinchScale
                    lastPinchFocusX = (event.getX(0) + event.getX(1)) * 0.5f
                    lastPinchFocusY = (event.getY(0) + event.getY(1)) * 0.5f
                    dragMode = FullscreenDragMode.PINCH_ZOOM
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragMode == FullscreenDragMode.PINCH_ZOOM) {
                    if (event.pointerCount >= 2 && pinchStartSpan > 0f) {
                        val curSpan = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)).coerceAtLeast(10f)
                        val newScale = (pinchStartScale * (curSpan / pinchStartSpan)).coerceIn(1.0f, 2.5f)
                        val focusX = (event.getX(0) + event.getX(1)) * 0.5f
                        val focusY = (event.getY(0) + event.getY(1)) * 0.5f
                        val dFocusX = focusX - lastPinchFocusX
                        val dFocusY = focusY - lastPinchFocusY
                        lastPinchFocusX = focusX
                        lastPinchFocusY = focusY
                        pinchScale = newScale
                        if (newScale <= 1.02f) {
                            pinchScale = 1.0f
                            panX = 0f
                            panY = 0f
                        } else {
                            val maxPanX = (w * (newScale - 1f)) * 0.5f
                            val maxPanY = (h * (newScale - 1f)) * 0.5f
                            panX = (panX + dFocusX).coerceIn(-maxPanX, maxPanX)
                            panY = (panY + dFocusY).coerceIn(-maxPanY, maxPanY)
                        }
                        applyVideoTransform()
                    }
                    return true
                }
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                when (dragMode) {
                    FullscreenDragMode.BRIGHTNESS -> {
                        val delta = -dy / (h * 0.65f)
                        brightnessFraction = (brightnessFraction + delta).coerceIn(0.01f, 1.0f)
                        activity.window.attributes = activity.window.attributes.apply {
                            screenBrightness = brightnessFraction
                        }
                    }
                    FullscreenDragMode.VOLUME -> {
                        val delta = -dy / (h * 0.65f)
                        volumeFraction = (volumeFraction + delta).coerceIn(0f, 1f)
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val target = (volumeFraction * maxVol).roundToInt().coerceIn(0, maxVol)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    }
                    FullscreenDragMode.SEEK -> {
                        val totalDx = event.x - downX
                        val maxSpanSec = if (cachedVideoDurationSec > 0.0) {
                            minOf(150.0, cachedVideoDurationSec)
                        } else {
                            120.0
                        }
                        val deltaSec = (totalDx / w) * maxSpanSec
                        seekDeltaSec = deltaSec
                        val upper = if (cachedVideoDurationSec > 0.0) cachedVideoDurationSec else (cachedVideoTimeSec + 180.0)
                        seekPreviewSec = (cachedVideoTimeSec + deltaSec).coerceIn(0.0, upper)
                    }
                    FullscreenDragMode.DISMISS_DOWN -> {
                        dismissDragDistancePx = (event.y - downY).coerceAtLeast(0f)
                    }
                    FullscreenDragMode.PINCH_ZOOM,
                    FullscreenDragMode.NONE -> Unit
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (dragMode == FullscreenDragMode.PINCH_ZOOM && event.pointerCount <= 2) {
                    if (pinchScale <= 1.02f) {
                        resetVideoZoom()
                    }
                    showOverlayToast("畫面縮放 ${String.format(Locale.US, "%.1fx", pinchScale)}")
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (temp2xActive) {
                    temp2xActive = false
                    setWebVideoPlaybackRate(selectedSpeed)
                }
                when {
                    pendingDoubleTapDirection != 0 -> {
                        val jump = pendingDoubleTapDirection * doubleTapJumpSeconds
                        pendingDoubleTapDirection = 0
                        seekWebVideoRelative(jump.toDouble())
                        doubleTapBannerNonce++
                        doubleTapBannerText = if (jump < 0) "倒退 ${abs(jump)} 秒" else "快轉 ${jump} 秒"
                        mainHandler.removeCallbacks(hideDoubleTapBannerRunnable)
                        mainHandler.postDelayed(hideDoubleTapBannerRunnable, 900L)
                    }
                    dragMode == FullscreenDragMode.SEEK -> {
                        seekWebVideoAbsolute(seekPreviewSec)
                    }
                    dragMode == FullscreenDragMode.PINCH_ZOOM -> {
                        if (pinchScale <= 1.02f) resetVideoZoom()
                    }
                    dragMode == FullscreenDragMode.DISMISS_DOWN -> {
                        val shouldExit = dismissDragDistancePx >= dismissThresholdPx
                        dismissDragDistancePx = 0f
                        dragMode = FullscreenDragMode.NONE
                        isMultiTouch = false
                        if (shouldExit) {
                            onExitClick()
                        }
                        return true
                    }
                }
                dismissDragDistancePx = 0f
                dragMode = FullscreenDragMode.NONE
                isMultiTouch = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (temp2xActive) {
                    temp2xActive = false
                    setWebVideoPlaybackRate(selectedSpeed)
                }
                pendingDoubleTapDirection = 0
                dismissDragDistancePx = 0f
                dragMode = FullscreenDragMode.NONE
                isMultiTouch = false
                return true
            }
        }
        return true
    }

    private fun syncWebVideoMetrics() {
        val wv = webViewProvider() ?: return
        wv.evaluateJavascript(
            """(function(){
                var m = window.__fbDispatchVideoCmd ? window.__fbDispatchVideoCmd({type:'queryMetrics'}) : null;
                if (m) return m;
                if (window.__fbCachedRemoteMetrics) return window.__fbCachedRemoteMetrics;
                var v = document.querySelector('video');
                if (!v) return '';
                return (v.currentTime||0)+'|'+(v.duration||0)+'|'+(v.playbackRate||1);
            })();""".trimIndent(),
        ) { raw ->
            val clean = raw?.trim('"').orEmpty()
            val parts = clean.split('|')
            if (parts.size >= 2) {
                val cur = parts[0].toDoubleOrNull()
                val dur = parts[1].toDoubleOrNull()
                if (cur != null && cur.isFinite()) cachedVideoTimeSec = cur
                if (dur != null && dur.isFinite() && dur > 0.0) cachedVideoDurationSec = dur
            }
        }
    }

    private fun seekWebVideoAbsolute(targetSeconds: Double) {
        val safeSec = targetSeconds.coerceAtLeast(0.0)
        cachedVideoTimeSec = safeSec
        webViewProvider()?.evaluateJavascript(
            """(function(){
                if (window.__fbDispatchVideoCmd) {
                    window.__fbDispatchVideoCmd({type:'seekAbs', time:${safeSec}});
                    return;
                }
                var v = document.querySelector('video');
                if (v) {
                    var d = isFinite(v.duration) ? v.duration : ${safeSec};
                    v.currentTime = Math.max(0, Math.min(d, ${safeSec}));
                }
            })();""".trimIndent(),
            null,
        )
    }

    private fun seekWebVideoRelative(deltaSeconds: Double) {
        webViewProvider()?.evaluateJavascript(
            """(function(){
                if (window.__fbDispatchVideoCmd) {
                    var res = window.__fbDispatchVideoCmd({type:'seekRel', delta:${deltaSeconds}});
                    if (typeof res === 'number' && isFinite(res)) return res;
                }
                var v = document.querySelector('video');
                if (v) {
                    var d = isFinite(v.duration) ? v.duration : (v.currentTime + 600);
                    v.currentTime = Math.max(0, Math.min(d, (v.currentTime || 0) + (${deltaSeconds})));
                    return v.currentTime;
                }
            })();""".trimIndent(),
        ) { raw ->
            raw?.toDoubleOrNull()?.let { if (it.isFinite()) cachedVideoTimeSec = it }
        }
    }

    private fun setWebVideoPlaybackRate(rate: Float) {
        webViewProvider()?.evaluateJavascript(
            """(function(){
                if (window.__fbDispatchVideoCmd) {
                    window.__fbDispatchVideoCmd({type:'rate', rate:${rate}});
                    return;
                }
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) vids[i].playbackRate = ${rate};
            })();""".trimIndent(),
            null,
        )
    }

    private fun setWebVideoFillMode(fill: Boolean) {
        val mode = if (fill) "cover" else "contain"
        webViewProvider()?.evaluateJavascript(
            """(function(){
                if (window.__fbDispatchVideoCmd) {
                    window.__fbDispatchVideoCmd({type:'fill', fill:${fill}});
                    return;
                }
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) vids[i].style.objectFit = '$mode';
            })();""".trimIndent(),
            null,
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun FullscreenHudAndToolbarOverlay() {
        if (isInPipMode || isTakingScreenshot) return
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            // Top 2.0x long-press badge
            AnimatedVisibility(
                visible = temp2xActive && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 50.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "▶▶ 2.0x 倍速播放中（放開恢復）",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Pinch zoom HUD
            AnimatedVisibility(
                visible = dragMode == FullscreenDragMode.PINCH_ZOOM && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 50.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "畫面縮放 ${String.format(Locale.US, "%.1fx", pinchScale)}",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Transient toast banner
            AnimatedVisibility(
                visible = overlayToastText != null && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 26.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.76f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = overlayToastText.orEmpty(),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Left Brightness HUD
            AnimatedVisibility(
                visible = dragMode == FullscreenDragMode.BRIGHTNESS && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp),
            ) {
                FullscreenMeterHud(
                    icon = Icons.Rounded.Brightness6,
                    label = "亮度 ${(brightnessFraction * 100f).roundToInt()}%",
                    fraction = brightnessFraction,
                )
            }

            // Right Volume HUD
            AnimatedVisibility(
                visible = dragMode == FullscreenDragMode.VOLUME && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 20.dp),
            ) {
                FullscreenMeterHud(
                    icon = Icons.Rounded.VolumeUp,
                    label = "音量 ${(volumeFraction * 100f).roundToInt()}%",
                    fraction = volumeFraction,
                )
            }

            // Center Swipe-Down to Exit Fullscreen HUD
            AnimatedVisibility(
                visible = dragMode == FullscreenDragMode.DISMISS_DOWN && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp),
            ) {
                val readyToExit = dismissDragDistancePx >= dismissThresholdPx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(
                            0.9.dp,
                            if (readyToExit) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.28f),
                            RoundedCornerShape(99.dp),
                        )
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (readyToExit) "放開退出全螢幕" else "繼續下滑退出全螢幕",
                        color = if (readyToExit) Color(0xFF38BDF8) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Center Horizontal Drag Seek HUD
            AnimatedVisibility(
                visible = dragMode == FullscreenDragMode.SEEK && !isScreenLocked,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                val sign = if (seekDeltaSec >= 0.0) "+" else "-"
                val absDelta = abs(seekDeltaSec).roundToInt()
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${formatSecondsClock(seekPreviewSec)} / ${formatSecondsClock(cachedVideoDurationSec)}",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "$sign${absDelta} 秒",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // Center Double-tap Jump HUD
            AnimatedVisibility(
                visible = doubleTapBannerText != null && !isScreenLocked && dragMode == FullscreenDragMode.NONE,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                val msg = doubleTapBannerText.orEmpty()
                val isBack = msg.startsWith("倒退")
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.74f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (isBack) Icons.Rounded.FastRewind else Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = msg,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Screen Locked Unlock Pill
            if (isScreenLocked) {
                AnimatedVisibility(
                    visible = showLockChipWhenLocked,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 18.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .onGloballyPositioned { coords ->
                                interactiveBounds["unlock_pill"] = coords.boundsInWindow()
                            }
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.Black.copy(alpha = 0.75f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(99.dp))
                            .clickable {
                                isScreenLocked = false
                                showLockChipWhenLocked = false
                                hudControlsVisible = true
                                scheduleHudAutoHide()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = "解鎖螢幕", tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                        Text("點此解鎖", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                // Top-Right Exit Fullscreen X Button (shows together with HUD controls)
                AnimatedVisibility(
                    visible = hudControlsVisible || toolbarExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .onGloballyPositioned { coords ->
                                interactiveBounds["exit_pill"] = coords.boundsInWindow()
                            }
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xE00B0D12))
                            .border(0.9.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            .clickable { onExitClick() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "退出全螢幕",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Top-Center Dynamic Control Island (Scheme A: zero overlap with Top-Left title & Top-Right YouTube controls)
                AnimatedVisibility(
                    visible = hudControlsVisible || toolbarExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    interactiveBounds["top_pill"] = coords.boundsInWindow()
                                }
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xE00B0D12))
                                .border(0.9.dp, Color(0xFF38BDF8).copy(alpha = 0.48f), RoundedCornerShape(99.dp))
                                .clickable {
                                    toolbarExpanded = !toolbarExpanded
                                    hudControlsVisible = true
                                    scheduleHudAutoHide()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(Color(0xFF38BDF8).copy(alpha = 0.18f))
                                    .border(0.6.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), RoundedCornerShape(99.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "${selectedSpeed}x",
                                    color = Color(0xFF38BDF8),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (sleepTimerOption != WebSleepTimerOption.OFF) {
                                val sleepClock = if (sleepTimerOption == WebSleepTimerOption.END_OF_VIDEO) {
                                    "播完停"
                                } else {
                                    String.format(Locale.US, "%d:%02d", sleepRemainingSec / 60, sleepRemainingSec % 60)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bedtime,
                                        contentDescription = null,
                                        tint = Color(0xFF30D158),
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = sleepClock,
                                        color = Color(0xFF30D158),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            } else if (playlistMode != WebPlaylistMode.SEQUENTIAL) {
                                val modeIcon = when (playlistMode) {
                                    WebPlaylistMode.SHUFFLE -> Icons.Rounded.Shuffle
                                    WebPlaylistMode.SINGLE_LOOP -> Icons.Rounded.RepeatOne
                                    else -> Icons.Rounded.Repeat
                                }
                                Icon(
                                    imageVector = modeIcon,
                                    contentDescription = playlistMode.label,
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Text(
                                text = if (toolbarExpanded) "FlowBox 快控 ▴" else "FlowBox 快控 ▾",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        AnimatedVisibility(visible = toolbarExpanded) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 500.dp)
                                    .onGloballyPositioned { coords ->
                                        interactiveBounds["expanded_bar"] = coords.boundsInWindow()
                                    }
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color(0xEB0E121B))
                                    .border(0.8.dp, Color(0xFF38BDF8).copy(alpha = 0.28f), RoundedCornerShape(22.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                // Tier 1: Circular Quick-Action Triggers
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (onDownloadClick != null) {
                                        DynamicIslandQuickAction(
                                            icon = Icons.Rounded.Download,
                                            label = "下載",
                                            highlighted = true,
                                            onClick = { onDownloadClick.invoke() },
                                        )
                                    }
                                    DynamicIslandQuickAction(
                                        icon = Icons.Rounded.CameraAlt,
                                        label = "截圖",
                                        highlighted = false,
                                        onClick = { captureCleanScreenshot() },
                                    )
                                    if (pipSupported) {
                                        DynamicIslandQuickAction(
                                            icon = Icons.Rounded.PictureInPictureAlt,
                                            label = "小窗 PiP",
                                            highlighted = false,
                                            onClick = { enterFullscreenPip() },
                                        )
                                    }
                                    DynamicIslandQuickAction(
                                        icon = Icons.Rounded.ScreenRotation,
                                        label = if (isPortraitFullscreen) "切橫屏" else "旋轉",
                                        highlighted = isPortraitFullscreen,
                                        onClick = {
                                            toggleOrientation()
                                            scheduleHudAutoHide()
                                        },
                                    )
                                    DynamicIslandQuickAction(
                                        icon = Icons.Rounded.Lock,
                                        label = "鎖屏",
                                        highlighted = false,
                                        onClick = {
                                            toolbarExpanded = false
                                            isScreenLocked = true
                                            showLockChipWhenLocked = true
                                            mainHandler.removeCallbacks(hideLockChipRunnable)
                                            mainHandler.postDelayed(hideLockChipRunnable, 2_600L)
                                        },
                                    )
                                    DynamicIslandQuickAction(
                                        icon = Icons.Rounded.FullscreenExit,
                                        label = "退出",
                                        highlighted = false,
                                        onClick = { onExitClick() },
                                    )
                                }

                                // Tier 2A: Segmented Speed & Picture Fit / Pinch Zoom
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f).forEach { spd ->
                                        val active = abs(selectedSpeed - spd) < 0.01f
                                        Text(
                                            text = "${spd}x",
                                            color = if (active) Color(0xFF06131F) else Color.White.copy(alpha = 0.9f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(if (active) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f))
                                                .clickable {
                                                    selectedSpeed = spd
                                                    setWebVideoPlaybackRate(spd)
                                                }
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(2.dp))
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(if (fillVideoMode) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f))
                                            .clickable {
                                                fillVideoMode = !fillVideoMode
                                                setWebVideoFillMode(fillVideoMode)
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AspectRatio,
                                            contentDescription = null,
                                            tint = if (fillVideoMode) Color(0xFF06131F) else Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = if (fillVideoMode) "滿版" else "原比例",
                                            color = if (fillVideoMode) Color(0xFF06131F) else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    if (pinchScale > 1.02f) {
                                        Text(
                                            text = "縮放 ${String.format(Locale.US, "%.1fx", pinchScale)} · 重置",
                                            color = Color(0xFF06131F),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(Color(0xFF38BDF8))
                                                .clickable { resetVideoZoom() }
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                    Text(
                                        text = "雙擊 ±${doubleTapJumpSeconds}s",
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(Color.White.copy(alpha = 0.09f))
                                            .clickable {
                                                doubleTapJumpSeconds = when (doubleTapJumpSeconds) {
                                                    10 -> 15
                                                    15 -> 30
                                                    else -> 10
                                                }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    )
                                }

                                // Tier 2B: Music Playlist Loop / Shuffle + Next + Sleep Timer
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        Triple(WebPlaylistMode.LIST_LOOP, "清單循環", Icons.Rounded.Repeat),
                                        Triple(WebPlaylistMode.SHUFFLE, "隨機播放", Icons.Rounded.Shuffle),
                                        Triple(WebPlaylistMode.SINGLE_LOOP, "單曲循環", Icons.Rounded.RepeatOne),
                                    ).forEach { (modeOpt, labelOpt, iconOpt) ->
                                        val selectedOpt = playlistMode == modeOpt
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(if (selectedOpt) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f))
                                                .border(
                                                    width = 0.6.dp,
                                                    color = if (selectedOpt) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.14f),
                                                    shape = RoundedCornerShape(99.dp),
                                                )
                                                .clickable {
                                                    val targetMode = if (selectedOpt) WebPlaylistMode.SEQUENTIAL else modeOpt
                                                    applyPlaylistMode(targetMode)
                                                }
                                                .padding(horizontal = 9.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = iconOpt,
                                                contentDescription = null,
                                                tint = if (selectedOpt) Color(0xFF06131F) else Color.White,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = labelOpt,
                                                color = if (selectedOpt) Color(0xFF06131F) else Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(Color.White.copy(alpha = 0.11f))
                                            .clickable {
                                                webViewProvider()?.evaluateJavascript(
                                                    "window.__fbAdvancePlaylist && window.__fbAdvancePlaylist(true);",
                                                    null,
                                                )
                                                showOverlayToast("切換下一首")
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                        Text("下一首", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }

                                    val sleepActive = sleepTimerOption != WebSleepTimerOption.OFF
                                    val sleepText = when {
                                        sleepTimerOption == WebSleepTimerOption.OFF -> "睡眠定時"
                                        sleepTimerOption == WebSleepTimerOption.END_OF_VIDEO -> "睡眠：播完本片"
                                        else -> {
                                            val mins = sleepRemainingSec / 60
                                            val secs = sleepRemainingSec % 60
                                            String.format(Locale.US, "睡眠 %d:%02d", mins, secs)
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(if (sleepActive) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f))
                                            .clickable { cycleSleepTimer() }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Bedtime,
                                            contentDescription = null,
                                            tint = if (sleepActive) Color(0xFF06131F) else Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text(
                                            text = sleepText,
                                            color = if (sleepActive) Color(0xFF06131F) else Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenMeterHud(
    icon: ImageVector,
    label: String,
    fraction: Float,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.74f))
            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(18.dp))
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(78.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0.02f, 1f))
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color(0xFF38BDF8)),
            )
        }
        Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DynamicIslandQuickAction(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (highlighted) Color(0xFF38BDF8).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                .border(
                    width = 0.8.dp,
                    color = if (highlighted) Color(0xFF38BDF8).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.16f),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) Color(0xFF38BDF8) else Color.White,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = label,
            color = if (highlighted) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.86f),
            fontSize = 10.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

internal fun applyWebViewAuthAndCompatSettings(webView: WebView, effectiveUserAgent: String) {
    val settings = webView.settings
    if (settings.userAgentString != effectiveUserAgent) {
        settings.userAgentString = effectiveUserAgent
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        runCatching {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
        runCatching {
            val fullVersion = BrowserUserAgentHelper.extractChromeVersion(effectiveUserAgent)
            val majorVersion = fullVersion.substringBefore('.').ifBlank { "131" }
            val isDesktop = BrowserUserAgentHelper.isDesktopUserAgent(effectiveUserAgent)
            val brands = listOf(
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Google Chrome")
                    .setMajorVersion(majorVersion)
                    .setFullVersion(fullVersion)
                    .build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Chromium")
                    .setMajorVersion(majorVersion)
                    .setFullVersion(fullVersion)
                    .build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Not_A Brand")
                    .setMajorVersion("24")
                    .setFullVersion("24.0.0.0")
                    .build(),
            )
            val metadata = UserAgentMetadata.Builder()
                .setBrandVersionList(brands)
                .setFullVersion(fullVersion)
                .setPlatform(if (isDesktop) "Windows" else "Android")
                .setPlatformVersion(if (isDesktop) "10.0.0" else "${Build.VERSION.RELEASE}.0.0")
                .setArchitecture(if (isDesktop) "x86" else "")
                .setModel(if (isDesktop) "" else Build.MODEL.orEmpty())
                .setMobile(!isDesktop)
                .setBitness(if (isDesktop) 64 else UserAgentMetadata.BITNESS_DEFAULT)
                .setWow64(false)
                .build()
            WebSettingsCompat.setUserAgentMetadata(settings, metadata)
        }
    }
}

internal fun syncWebViewUserAgentForUrl(
    webView: WebView?,
    url: String?,
    defaultMobileUaRef: AtomicReference<String?>,
    isDesktopModeRef: AtomicBoolean,
) {
    val wv = webView ?: return
    val mobileUa = defaultMobileUaRef.get() ?: return
    val desired = BrowserUserAgentHelper.resolveEffectiveUserAgent(
        defaultMobileUserAgent = mobileUa,
        isDesktopMode = isDesktopModeRef.get(),
        targetUrl = url,
    )
    applyWebViewAuthAndCompatSettings(wv, desired)
}

internal fun applyReadableViewportZoomSettings(webView: WebView) {
    val fontScale = webView.resources.configuration.fontScale
    // 當手機系統字體或顯示縮放比正常偏大時，適度補償 textZoom 避免把網站排版撐爆
    val compensatedZoom = if (fontScale > 1.05f) {
        (100f / fontScale).toInt().coerceIn(75, 100)
    } else {
        100
    }
    webView.settings.textZoom = compensatedZoom
}

internal fun injectAdBlockScripts(webView: WebView?, url: String?) {
    val wv = webView ?: return
    val resolved = url.orEmpty()
    if (BrowserUserAgentHelper.isGoogleAuthUrl(resolved)) return
    if (BrowserUserAgentHelper.isYouTubeUrl(resolved)) {
        wv.evaluateJavascript(BrowserAdBlocker.YOUTUBE_DOCUMENT_START_ADBLOCK_JS, null)
    } else {
        wv.evaluateJavascript(BrowserAdBlocker.GENERIC_COSMETIC_ADBLOCK_JS, null)
    }
}

internal fun applyIncognitoWebViewSettings(webView: WebView, incognito: Boolean) {
    webView.settings.apply {
        cacheMode = if (incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        @Suppress("DEPRECATION")
        saveFormData = !incognito
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !incognito)
}

internal fun clearIncognitoBrowserData(webView: WebView, context: Context) {
    runCatching { webView.clearCache(true) }
    runCatching { webView.clearHistory() }
    runCatching { webView.clearFormData() }
    runCatching { webView.clearSslPreferences() }
    runCatching { WebStorage.getInstance().deleteAllData() }
    runCatching {
        CookieManager.getInstance().removeSessionCookies(null)
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
    runCatching {
        val db = WebViewDatabase.getInstance(context)
        db.clearHttpAuthUsernamePassword()
        @Suppress("DEPRECATION")
        db.clearFormData()
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun createSecuredBrowserWebView(
    context: Context,
    initialUrl: String,
    initialDesktopMode: Boolean,
    initialIncognito: Boolean,
    initialBackgroundKeepAlive: Boolean = true,
    adBlockEnabledRef: AtomicBoolean,
    isDesktopModeRef: AtomicBoolean,
    defaultMobileUaRef: AtomicReference<String?>,
    currentUrlRef: AtomicReference<String>,
    injectYouTubeCleanupRef: AtomicBoolean = AtomicBoolean(false),
    sniffer: MediaUrlSniffer,
    onInitDefaultUserAgent: (String) -> Unit,
    onAdBlocked: (Int) -> Unit,
    onPageStart: (String) -> Unit,
    onPageFinish: (url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onHistoryUpdate: (url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onProgress: (Int) -> Unit,
    onTitle: (String?) -> Unit,
    onMagnetOrDownloadIntent: (String) -> Unit,
    onShowCustomView: (View, WebChromeClient.CustomViewCallback?) -> Unit,
    onHideCustomView: () -> Unit,
    onOpenPopupWebView: (WebView) -> Unit,
    onClosePopupWebView: (WebView) -> Unit,
): BackgroundAudioWebView {
    return BackgroundAudioWebView(context).apply {
        keepAliveInBackground = initialBackgroundKeepAlive
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, !initialIncognito)

        val defaultMobileUa = settings.userAgentString
        onInitDefaultUserAgent(defaultMobileUa)
        defaultMobileUaRef.set(defaultMobileUa)

        val initialEffectiveUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
            defaultMobileUserAgent = defaultMobileUa,
            isDesktopMode = initialDesktopMode,
            targetUrl = initialUrl,
        )
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true

            // Security hardening: disable local file, content provider, and legacy access from WebView
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            @Suppress("DEPRECATION")
            savePassword = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
        }
        applyWebViewAuthAndCompatSettings(this, initialEffectiveUa)
        applyReadableViewportZoomSettings(this)
        applyIncognitoWebViewSettings(this, initialIncognito)

        addJavascriptInterface(
            FlowBoxAdBlockJsBridge(adBlockEnabledRef, onAdBlocked),
            "__FlowBoxAdBlock",
        )
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    VIDEO_CONTROL_BRIDGE_JS,
                    setOf("*"),
                )
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    """
                    (function(){
                      if (/(^|\.)youtube\.com$|youtu\.be$/i.test(location.hostname || '')) return;
                      ${BrowserAdBlocker.GENERIC_COSMETIC_ADBLOCK_JS}
                    })();
                    """.trimIndent(),
                    setOf("*"),
                )
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    BrowserAdBlocker.YOUTUBE_DOCUMENT_START_ADBLOCK_JS,
                    setOf(
                        "https://m.youtube.com",
                        "https://www.youtube.com",
                        "https://youtube.com",
                        "https://music.youtube.com",
                    ),
                )
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    BrowserUserAgentHelper.BACKGROUND_MEDIA_KEEPALIVE_JS,
                    setOf(
                        "https://m.youtube.com",
                        "https://www.youtube.com",
                        "https://youtube.com",
                        "https://music.youtube.com",
                        "https://m.bilibili.com",
                        "https://www.bilibili.com",
                    ),
                )
                WebViewCompat.addDocumentStartJavaScript(
                    this,
                    YOUTUBE_HIGH_QUALITY_JS,
                    setOf(
                        "https://m.youtube.com",
                        "https://www.youtube.com",
                        "https://youtube.com",
                        "https://music.youtube.com",
                    ),
                )
            }
        }

        var lastDesktopRewriteSource = ""
        var lastDesktopRewriteAtMs = 0L

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val target = request?.url?.toString() ?: return false
                if (target.startsWith("magnet:", ignoreCase = true) && request.isForMainFrame) {
                    onMagnetOrDownloadIntent(target)
                    return true
                }
                if (adBlockEnabledRef.get() && BrowserAdBlocker.shouldBlockPopup(target, currentUrlRef.get())) {
                    onAdBlocked(1)
                    return true
                }
                if (BrowserUrlFormatter.isAllowedWebViewUrl(target)) {
                    if (request.isForMainFrame) {
                        if (isDesktopModeRef.get() && view != null) {
                            val rewritten = BrowserUserAgentHelper.rewriteUrlForDesktopMode(
                                url = target,
                                isDesktopMode = true,
                            )
                            val now = System.currentTimeMillis()
                            if (rewritten != target &&
                                !(lastDesktopRewriteSource == target && now - lastDesktopRewriteAtMs < 2_500L)
                            ) {
                                lastDesktopRewriteSource = target
                                lastDesktopRewriteAtMs = now
                                syncWebViewUserAgentForUrl(view, rewritten, defaultMobileUaRef, isDesktopModeRef)
                                view.loadUrl(rewritten)
                                return true
                            }
                        }
                        syncWebViewUserAgentForUrl(view, target, defaultMobileUaRef, isDesktopModeRef)
                    }
                    return false
                }
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank()) {
                    syncWebViewUserAgentForUrl(view, url, defaultMobileUaRef, isDesktopModeRef)
                    if (isDesktopModeRef.get() && !BrowserUserAgentHelper.isGoogleAuthUrl(url)) {
                        view?.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                    } else if (!isDesktopModeRef.get() &&
                        !BrowserUserAgentHelper.isGoogleAuthUrl(url) &&
                        !BrowserUserAgentHelper.isYouTubeUrl(url)
                    ) {
                        view?.evaluateJavascript(GENERAL_MOBILE_VIEWPORT_JS, null)
                    }
                    view?.evaluateJavascript(BrowserUserAgentHelper.BACKGROUND_MEDIA_KEEPALIVE_JS, null)
                    view?.evaluateJavascript(VIDEO_CONTROL_BRIDGE_JS, null)
                    if (adBlockEnabledRef.get()) {
                        injectAdBlockScripts(view, url)
                    }
                    if (BrowserUserAgentHelper.isYouTubeUrl(url)) {
                        view?.evaluateJavascript(YOUTUBE_HIGH_QUALITY_JS, null)
                        if (injectYouTubeCleanupRef.get()) {
                            view?.evaluateJavascript(YOUTUBE_IMMERSIVE_CLEANUP_JS, null)
                        }
                    }
                    onPageStart(url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val resolved = url ?: view?.url.orEmpty()
                if (isDesktopModeRef.get() && !BrowserUserAgentHelper.isGoogleAuthUrl(resolved)) {
                    view?.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                } else if (!isDesktopModeRef.get() &&
                    !BrowserUserAgentHelper.isGoogleAuthUrl(resolved) &&
                    !BrowserUserAgentHelper.isYouTubeUrl(resolved)
                ) {
                    view?.evaluateJavascript(GENERAL_MOBILE_VIEWPORT_JS, null)
                }
                view?.evaluateJavascript(BrowserUserAgentHelper.BACKGROUND_MEDIA_KEEPALIVE_JS, null)
                view?.evaluateJavascript(VIDEO_CONTROL_BRIDGE_JS, null)
                if (adBlockEnabledRef.get()) {
                    injectAdBlockScripts(view, resolved)
                }
                if (BrowserUserAgentHelper.isYouTubeUrl(resolved)) {
                    view?.evaluateJavascript(YOUTUBE_HIGH_QUALITY_JS, null)
                    if (injectYouTubeCleanupRef.get()) {
                        view?.evaluateJavascript(YOUTUBE_IMMERSIVE_CLEANUP_JS, null)
                    }
                }
                onPageFinish(resolved, view?.canGoBack() == true, view?.canGoForward() == true)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                val resolved = url ?: view?.url.orEmpty()
                if (resolved.isNotBlank()) {
                    syncWebViewUserAgentForUrl(view, resolved, defaultMobileUaRef, isDesktopModeRef)
                    if (isDesktopModeRef.get() && !BrowserUserAgentHelper.isGoogleAuthUrl(resolved)) {
                        view?.evaluateJavascript(DESKTOP_VIEWPORT_JS, null)
                    } else if (!isDesktopModeRef.get() &&
                        !BrowserUserAgentHelper.isGoogleAuthUrl(resolved) &&
                        !BrowserUserAgentHelper.isYouTubeUrl(resolved)
                    ) {
                        view?.evaluateJavascript(GENERAL_MOBILE_VIEWPORT_JS, null)
                    }
                    if (adBlockEnabledRef.get()) {
                        injectAdBlockScripts(view, resolved)
                    }
                    if (BrowserUserAgentHelper.isYouTubeUrl(resolved)) {
                        view?.evaluateJavascript(YOUTUBE_HIGH_QUALITY_JS, null)
                        if (injectYouTubeCleanupRef.get()) {
                            view?.evaluateJavascript(YOUTUBE_IMMERSIVE_CLEANUP_JS, null)
                        }
                    }
                    onHistoryUpdate(resolved, view?.canGoBack() == true, view?.canGoForward() == true)
                }
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString()
                if (!reqUrl.isNullOrBlank()) {
                    val isMainFrame = request.isForMainFrame
                    if (adBlockEnabledRef.get() &&
                        !isMainFrame &&
                        BrowserAdBlocker.shouldBlockRequest(reqUrl, isForMainFrame = false)
                    ) {
                        onAdBlocked(1)
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    val headers = request.requestHeaders ?: emptyMap()
                    val mimeHint = headers["Accept"] ?: headers["accept"]
                    sniffer.inspectRequest(
                        url = reqUrl,
                        requestHeaders = headers,
                        mimeHint = mimeHint,
                        pageUrl = null,
                    )
                }
                return super.shouldInterceptRequest(view, request)
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                onTitle(title)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null) {
                    onShowCustomView(view, callback)
                } else {
                    runCatching { callback?.onCustomViewHidden() }
                }
            }

            override fun onHideCustomView() {
                onHideCustomView()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean {
                val adBlockOn = adBlockEnabledRef.get()
                val hitExtra = view?.hitTestResult?.extra
                val isAuthPopup = BrowserUserAgentHelper.isGoogleAuthUrl(currentUrlRef.get()) ||
                    BrowserUserAgentHelper.isGoogleAuthUrl(hitExtra)
                if (adBlockOn && !isUserGesture && !isAuthPopup) {
                    onAdBlocked(1)
                    return false
                }
                if (adBlockOn && !hitExtra.isNullOrBlank() && BrowserAdBlocker.shouldBlockPopup(hitExtra, currentUrlRef.get())) {
                    onAdBlocked(1)
                    return false
                }
                if (resultMsg != null && view != null) {
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                    val popup = WebView(view.context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, !initialIncognito)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            @Suppress("DEPRECATION")
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = true
                            allowFileAccess = false
                            allowContentAccess = false
                            setGeolocationEnabled(false)
                            @Suppress("DEPRECATION")
                            savePassword = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                        }
                        val mobileUa = defaultMobileUaRef.get() ?: settings.userAgentString
                        val popupUa = BrowserUserAgentHelper.resolveEffectiveUserAgent(
                            defaultMobileUserAgent = mobileUa,
                            isDesktopMode = isDesktopModeRef.get(),
                            targetUrl = hitExtra ?: currentUrlRef.get(),
                        )
                        applyWebViewAuthAndCompatSettings(this, popupUa)
                        applyReadableViewportZoomSettings(this)
                        val popupInstance = this
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                popupView: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val popupUrl = request?.url?.toString() ?: return false
                                if (adBlockEnabledRef.get() &&
                                    BrowserAdBlocker.shouldBlockPopup(popupUrl, currentUrlRef.get())
                                ) {
                                    onAdBlocked(1)
                                    onClosePopupWebView(popupInstance)
                                    return true
                                }
                                if (BrowserUrlFormatter.isAllowedWebViewUrl(popupUrl)) {
                                    syncWebViewUserAgentForUrl(popupView, popupUrl, defaultMobileUaRef, isDesktopModeRef)
                                    return false
                                }
                                return true
                            }

                            override fun onPageStarted(popupView: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) {
                                    syncWebViewUserAgentForUrl(popupView, url, defaultMobileUaRef, isDesktopModeRef)
                                }
                            }

                            override fun onPageFinished(popupView: WebView?, url: String?) {
                                runCatching { CookieManager.getInstance().flush() }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onCloseWindow(window: WebView?) {
                                onClosePopupWebView(popupInstance)
                            }
                        }
                    }
                    transport.webView = popup
                    resultMsg.sendToTarget()
                    onOpenPopupWebView(popup)
                    return true
                }
                if (!hitExtra.isNullOrBlank() && BrowserUrlFormatter.isAllowedWebViewUrl(hitExtra)) {
                    syncWebViewUserAgentForUrl(view, hitExtra, defaultMobileUaRef, isDesktopModeRef)
                    view?.loadUrl(hitExtra)
                    return false
                }
                if (adBlockOn) onAdBlocked(1)
                return false
            }
        }

        setDownloadListener { url, _, _, _, _ ->
            if (!url.isNullOrBlank()) {
                onMagnetOrDownloadIntent(url)
            }
        }

        loadUrl(initialUrl)
    }
}

@Composable
internal fun SharedPopupWebViewDialog(
    popupWebView: WebView,
    onDismiss: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "安全登入 / 驗證視窗",
                    color = colors.onBackground,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "關閉登入視窗",
                        tint = colors.onBackground,
                    )
                }
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { popupWebView },
            )
        }
    }
}

@Composable
internal fun SharedImportCookieDialog(
    targetDomain: String,
    value: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceElevated,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = {
            Text("匯入 $targetDomain Cookie", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "若帳號啟用 Passkey/兩步驟驗證導致 WebView 無法登入，可貼上瀏覽器匯出的 Netscape cookies.txt 或 Cookie 標頭字串，將同步寫入內建瀏覽器與下載引擎。",
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    placeholder = { Text("貼上 cookies.txt 內容或 SID=...; HSID=...", fontSize = 12.sp) },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("匯入並套用", color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceMuted)
            }
        },
    )
}

@Composable
internal fun ToastBannerPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalFlowBoxColors.current
    Surface(
        color = colors.glassSurface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(99.dp),
        modifier = modifier.border(0.5.dp, colors.primary.copy(alpha = 0.5f), RoundedCornerShape(99.dp)),
    ) {
        Text(
            text = text,
            color = colors.onBackground,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/**
 * 底部嗅探浮動條：偵測到串流時出現，蓋在網頁內容上方。
 *
 * 關掉方式有兩種：右邊的 X，或向左／向右滑動整條把它滑掉。滑動時整條跟著手指走，
 * 放開時位移超過 120dp 就往滑動方向滑出＋淡出（200ms），再通知上層關掉；
 * 沒超過就彈回原位。垂直捲動不會觸發（水平門檻把關），點按鈕也不受影響。
 * 注意：左右滑是從這條浮動條上開始才會滑掉它；滑動過程中它會吃掉水平拖曳事件，
 * 所以在這條窄條上左右滑不會觸發分頁切換（網頁其他區域照常）。
 *
 * 小螢幕塞不下是舊版的另一個問題：48dp 按鈕 × 4 顆加上文字，360dp 寬的手機會把
 * 最右邊的 X 推出畫面外，導致看起來關不掉。這版全部改 40dp、13sp、間距縮小，
 * 「全螢幕」改成只有圖示，文字欄位用 weight(1f)＋省略號吸收剩餘寬度，
 * 固定寬度的部分合計不到 300dp，X 永遠留在畫面內。
 */
@Composable
internal fun SnifferCompactDismissiblePill(
    detectedStreams: List<SniffedMediaItem>,
    onInspectStreams: () -> Unit,
    onDismiss: () -> Unit,
    onQuickDownload: (() -> Unit)? = null,
    onRequestVideoFullscreen: (() -> Unit)? = null,
) {
    val colors = LocalFlowBoxColors.current
    val density = LocalDensity.current
    val dismissOffsetX = remember { Animatable(0f) }
    val dismissAlpha = remember { Animatable(1f) }
    // 下面手勢回呼是非 suspend 的 lambda，不能直接呼叫 Animatable.snapTo（suspend），
    // 用這個 scope 派發；animateTo 則留在 awaitEachGesture 的 suspend 區塊內直接呼叫即可。
    val dismissScope = rememberCoroutineScope()
    var pillWidthPx by remember { mutableIntStateOf(0) }
    var dismissTriggered by remember { mutableStateOf(false) }

    FlowBoxGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { pillWidthPx = it.width }
            .offset { IntOffset(dismissOffsetX.value.roundToInt(), 0) }
            .graphicsLayer { alpha = dismissAlpha.value }
            .pointerInput(density) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var totalDrag = Offset.Zero
                    val slopChange = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        // 注意：Compose 1.7 的水平觸控門檻回呼，overSlop 是 Float（只有水平方向的超量），
                        // 不是 Offset；直接加到 Offset 會型別錯誤，改成只加 x 分量。
                        totalDrag += Offset(overSlop, 0f)
                        change.consume()
                        // onTouchSlopReached 是非 suspend 回呼，snapTo（suspend）不能直接呼叫，
                        // 用 scope 派發；先把目標值存到區域變數，避免 coroutine 讀到之後被改掉的值。
                        val targetX = totalDrag.x
                        dismissScope.launch { dismissOffsetX.snapTo(targetX) }
                    }
                    if (slopChange == null) {
                        // 點按，或垂直方向先超過門檻（垂直捲動）：不做任何事。
                        return@awaitEachGesture
                    }
                    // 繼續追蹤同一根手指，整條跟著手指左右走。
                    drag(slopChange.id) { change ->
                        // 與 change.positionChange() 相同的意思（這裡 consume() 緊接在後，
                        // 還沒有其他消費者先吃掉這次位移），用原始位移直接算，避免 API 差異。
                        totalDrag += change.position - change.previousPosition
                        change.consume()
                        val targetX = totalDrag.x
                        dismissScope.launch { dismissOffsetX.snapTo(targetX) }
                    }
                    val thresholdPx = 120f * density.density
                    if (abs(totalDrag.x) > thresholdPx && !dismissTriggered) {
                        dismissTriggered = true
                        // 往滑動方向滑出畫面＋淡出，再通知上層關掉。
                        val targetX = if (totalDrag.x < 0) {
                            -(pillWidthPx + 40f)
                        } else {
                            pillWidthPx + 40f
                        }
                        dismissScope.launch {
                            launch {
                                dismissAlpha.animateTo(0f, tween(durationMillis = 200))
                            }
                            dismissOffsetX.animateTo(
                                targetX,
                                tween(durationMillis = 200, easing = FastOutSlowInEasing),
                            )
                            onDismiss()
                        }
                    } else if (!dismissTriggered) {
                        // 沒滑夠：彈回原位。
                        dismissScope.launch {
                            dismissOffsetX.animateTo(
                                0f,
                                tween(durationMillis = 200, easing = FastOutSlowInEasing),
                            )
                        }
                    }
                }
            },
        cornerRadius = 18.dp,
        tintColor = colors.surfaceElevated.copy(alpha = 0.96f),
        useHazeBackdrop = false,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Radar,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )

            Text(
                text = "偵測到 ${detectedStreams.size} 個串流",
                color = colors.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (onRequestVideoFullscreen != null) {
                Surface(
                    color = colors.trackBackground,
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
                        .clip(RoundedCornerShape(99.dp))
                        .clickable(onClick = onRequestVideoFullscreen),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "影片全螢幕播放",
                            tint = colors.onBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (onQuickDownload != null) {
                Surface(
                    color = colors.trackBackground,
                    shape = RoundedCornerShape(99.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .border(0.5.dp, colors.glassBorder, RoundedCornerShape(99.dp))
                        .clip(RoundedCornerShape(99.dp))
                        .clickable(onClick = onInspectStreams),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "清單",
                            color = colors.onBackground,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Button(
                    onClick = onQuickDownload,
                    shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Text(
                        text = "下載此影片",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else {
                Button(
                    onClick = onInspectStreams,
                    shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Text(
                        text = "檢視下載",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.trackBackground)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "關閉浮動嗅探條",
                    tint = colors.onSurfaceMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun DetectedStreamsSheetContent(
    pageTitle: String,
    currentUrl: String,
    streams: List<SniffedMediaItem>,
    onSelectStream: (SniffedMediaItem) -> Unit,
    onParsePage: () -> Unit,
    onClearStreams: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "偵測到的可下載影音 (${streams.size})",
                    color = colors.onBackground,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = pageTitle.ifBlank { BrowserUrlFormatter.formatAddressLabel(currentUrl) },
                    color = colors.onSurfaceMuted,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (streams.isNotEmpty()) {
                TextButton(onClick = onClearStreams) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("清空", fontSize = 12.sp)
                }
            }
        }

        FlowBoxGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onParsePage),
            cornerRadius = 16.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "以 yt-dlp 解析目前完整網頁 / 清單",
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = BrowserUrlFormatter.formatAddressLabel(currentUrl),
                        color = colors.onSurfaceMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = colors.primary,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(streams, key = { it.id }) { stream ->
                FlowBoxGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectStream(stream) },
                    cornerRadius = 16.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val badgeLabel = when (stream.mediaType) {
                            SniffedMediaType.HLS_M3U8 -> "M3U8"
                            SniffedMediaType.DASH_MPD -> "MPD"
                            SniffedMediaType.MP4 -> "MP4"
                            SniffedMediaType.AUDIO -> "AUDIO"
                            SniffedMediaType.OTHER -> "MEDIA"
                        }
                        Surface(
                            color = colors.primary.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = badgeLabel,
                                color = colors.primary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stream.title,
                                color = colors.onBackground,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stream.url,
                                color = colors.onSurfaceMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        IconButton(onClick = { onSelectStream(stream) }) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "下載此串流",
                                tint = colors.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BrowserModeTogglePill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    val colors = LocalFlowBoxColors.current
    val bgColor = if (active) activeColor.copy(alpha = if (colors.isDark) 0.22f else 0.14f) else colors.glassSurface
    val borderColor = if (active) activeColor.copy(alpha = 0.65f) else colors.glassBorder
    val fgColor = if (active) activeColor else colors.onSurfaceMuted

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bgColor)
            .border(0.5.dp, borderColor, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fgColor,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            color = if (active) colors.onBackground else colors.onSurfaceMuted,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}
