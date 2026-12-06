package com.flowbox.feature.browser

import java.net.URI
import java.util.Locale

/**
 * Pure Kotlin AdBlock & popup/window ad filter for WebView request interception.
 */
object BrowserAdBlocker {
    val AD_BLOCK_HOSTS: Set<String> = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "amazon-adsystem.com",
        "adnxs.com",
        "adsrvr.org",
        "advertising.com",
        "adform.net",
        "adcolony.com",
        "adroll.com",
        "adsafeprotected.com",
        "applovin.com",
        "bidswitch.net",
        "casalemedia.com",
        "criteo.com",
        "criteo.net",
        "exoclick.com",
        "exosrv.com",
        "juicyads.com",
        "trafficjunky.net",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "hilltopads.net",
        "clickadu.com",
        "richpush.co",
        "mgid.com",
        "outbrain.com",
        "taboola.com",
        "revcontent.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "openx.com",
        "indexexchange.com",
        "sharethrough.com",
        "smartadserver.com",
        "teads.tv",
        "triplelift.com",
        "yieldmo.com",
        "mediavine.com",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "amplitude.com",
        "appsflyer.com",
        "adjust.com",
        "branch.io",
        "flurry.com",
        "umeng.com",
        "cnzz.com",
        "pos.baidu.com",
        "cpro.baidu.com",
        "eclick.baidu.com",
        "hm.baidu.com",
        "union.sogou.com",
        "pangle.io",
        "pangolin-sdk-toutiao.com",
        "adskeeper.co.uk",
        "trafficstars.com",
        "ero-advertising.com",
        "tsyndicate.com",
        "realsrv.com",
        "ads.youtube.com",
        "fundingchoicesmessages.google.com",
        "tpc.googlesyndication.com",
        "pagead2.googlesyndication.com",
        "adservice.google.com.tw",
        "ad.doubleclick.net",
        "static.doubleclick.net",
        "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net",
        "mediavisor.doubleclick.net",
        "appier.net",
        "dable.io",
        "popin.cc",
        "innity.com",
        "tenmax.io",
        "bridgewell.com",
        "an.facebook.com",
        "ads-twitter.com",
        "analytics.tiktok.com",
        "adtago.s3.amazonaws.com",
        "adsterra.com",
        "effectivegatecpm.com",
        "highperformanceformat.com",
        "profitableratecpm.com",
        "acscdn.com",
        "onclkds.com",
        "clickadilla.com",
        "adspyglass.com",
        "trafficfactory.biz",
        "ad-maven.com",
        "dtscout.com",
        "a-ads.com",
        "adcash.com",
        "juicyads.net",
        "exoclick.net",
        "realsrv.net",
        "tsyndicate.net",
        "adskeeper.com",
        "stripchat.com",
        "chaturbate.com",
        "bongacams.com",
        "livejasmin.com",
        "cam4.com",
        "camsoda.com",
        "xlovecam.com",
        "jerkmate.com",
        "imlive.com",
        "flirt4free.com",
        "streamate.com",
        "myfreecams.com",
    )

    private val AD_SUBDOMAIN_PREFIXES = listOf(
        "ad.",
        "ads.",
        "adx.",
        "adv.",
        "adserver.",
        "adservice.",
        "adimg.",
        "banner.",
        "pop.",
        "popunder.",
        "promo.",
        "livead.",
        "tracker.",
        "telemetry.",
        "analytics.",
    )

    private val AD_SUBRESOURCE_PATH_REGEX = Regex(
        """(^|/)(pagead|adserver|adservice|ad_break|vast\.xml|vpaid|api/stats/ads|api/stats/atr|ptracking|get_midroll_[^/?]*|pcs/activeview|ad_data_204|adbanner|float_ad|floating_ad|bottom_ad|banner_ad|ad_img|adimg|click\.php|go\.php|out\.php|ad\.js|ads\.js|pop\.js|popup\.js|banner\.js|float\.js|adview|adclick|advert|sponsor|aff|popunder)(/|$|\?)""",
        RegexOption.IGNORE_CASE,
    )

    private val GOOGLEVIDEO_AD_QUERY_REGEX = Regex(
        """(^|&)(source=yt_ad|adformat=|oad=)""",
        RegexOption.IGNORE_CASE,
    )

    private val POPUP_PATH_REGEX = Regex(
        """(popunder|popup_ad|adclick|/aclk\?|/pagead/|/ads/click)""",
        RegexOption.IGNORE_CASE,
    )

    fun isAdHost(host: String?): Boolean {
        val normalized = host
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.removePrefix(".")
            ?.takeIf { it.isNotBlank() }
            ?: return false

        if (BrowserUserAgentHelper.isGoogleAuthHost(normalized)) {
            return false
        }

        if (AD_BLOCK_HOSTS.any { blocked ->
                normalized == blocked || normalized.endsWith(".$blocked")
            }
        ) {
            return true
        }

        return AD_SUBDOMAIN_PREFIXES.any { prefix -> normalized.startsWith(prefix) }
    }

    fun shouldBlockRequest(
        url: String?,
        isForMainFrame: Boolean = false,
    ): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        if (BrowserUserAgentHelper.isGoogleAuthUrl(trimmed)) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "http" && scheme != "https") return false

        val host = uri.host ?: return false
        if (isAdHost(host)) return true

        if (!isForMainFrame) {
            val pathAndQuery = buildString {
                append(uri.rawPath.orEmpty())
                if (!uri.rawQuery.isNullOrBlank()) {
                    append('?')
                    append(uri.rawQuery)
                }
            }
            if (AD_SUBRESOURCE_PATH_REGEX.containsMatchIn(pathAndQuery)) {
                return true
            }
            val normalizedHost = host.lowercase(Locale.ROOT)
            if ((normalizedHost == "googlevideo.com" || normalizedHost.endsWith(".googlevideo.com")) &&
                GOOGLEVIDEO_AD_QUERY_REGEX.containsMatchIn(uri.rawQuery.orEmpty())
            ) {
                return true
            }
        }
        return false
    }

    fun shouldBlockPopup(
        targetUrl: String?,
        currentPageUrl: String? = null,
    ): Boolean {
        val trimmed = targetUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (!BrowserUrlFormatter.isAllowedWebViewUrl(trimmed)) return true
        if (BrowserUserAgentHelper.isGoogleAuthUrl(trimmed) ||
            BrowserUserAgentHelper.isGoogleAuthUrl(currentPageUrl)
        ) {
            return false
        }
        if (shouldBlockRequest(trimmed, isForMainFrame = true)) return true
        if (POPUP_PATH_REGEX.containsMatchIn(trimmed)) return true
        val currentHost = currentPageUrl?.let { DomainCookieHelper.extractHost(it) }
        val targetHost = DomainCookieHelper.extractHost(trimmed)
        if (currentHost != null && targetHost != null && targetHost != currentHost && isAdHost(targetHost)) {
            return true
        }
        return false
    }

    /**
     * Injected at document-start on YouTube hosts to strip ad payloads from ytInitialPlayerResponse,
     * JSON.parse, fetch, and XHR before video playback initializes, plus auto-skip fallback.
     */
    const val YOUTUBE_DOCUMENT_START_ADBLOCK_JS: String = """
(function(){
  try {
    if (/^accounts\./i.test(location.hostname || '')) return;
    if (window.__FlowBoxAdBlock && !window.__FlowBoxAdBlock.isEnabled()) return;
    if (window.__flowboxYtAdBlockInstalled) return;
    window.__flowboxYtAdBlockInstalled = true;

    var AD_KEYS = {
      adPlacements: true,
      playerAds: true,
      adSlots: true,
      adBreakHeartbeatParams: true
    };
    var AD_RENDERER_KEYS = {
      adSlotRenderer: true,
      promotedSparklesWebRenderer: true,
      promotedSparklesTextSearchRenderer: true,
      inFeedAdLayoutRenderer: true,
      statementBannerRenderer: true,
      bannerPromoRenderer: true,
      mealbarPromoRenderer: true,
      companionAdRenderer: true,
      actionCompanionAdRenderer: true
    };

    function reportBlocked(count) {
      try {
        if (count > 0 && window.__FlowBoxAdBlock && window.__FlowBoxAdBlock.reportBlocked) {
          window.__FlowBoxAdBlock.reportBlocked(count);
        }
      } catch(e){}
    }

    function hasAdRenderer(obj) {
      if (!obj || typeof obj !== 'object') return false;
      for (var k in AD_RENDERER_KEYS) {
        if (Object.prototype.hasOwnProperty.call(obj, k)) return true;
      }
      if (obj.richItemRenderer && obj.richItemRenderer.content && hasAdRenderer(obj.richItemRenderer.content)) return true;
      if (obj.itemSectionRenderer && Array.isArray(obj.itemSectionRenderer.contents)) {
        var c = obj.itemSectionRenderer.contents;
        if (c.length === 1 && hasAdRenderer(c[0])) return true;
      }
      return false;
    }

    function stripAds(node, depth) {
      if (!node || typeof node !== 'object' || depth > 14) return 0;
      var removed = 0;
      if (Array.isArray(node)) {
        for (var i = node.length - 1; i >= 0; i--) {
          var item = node[i];
          if (hasAdRenderer(item)) {
            node.splice(i, 1);
            removed++;
          } else if (item && typeof item === 'object') {
            removed += stripAds(item, depth + 1);
          }
        }
        return removed;
      }
      for (var key in AD_KEYS) {
        if (Object.prototype.hasOwnProperty.call(node, key) && node[key] != null) {
          delete node[key];
          removed++;
        }
      }
      for (var rk in AD_RENDERER_KEYS) {
        if (Object.prototype.hasOwnProperty.call(node, rk) && node[rk] != null) {
          delete node[rk];
          removed++;
        }
      }
      for (var prop in node) {
        if (!Object.prototype.hasOwnProperty.call(node, prop)) continue;
        var val = node[prop];
        if (val && typeof val === 'object') {
          removed += stripAds(val, depth + 1);
        }
      }
      return removed;
    }

    function maybeCleanYouTubePayload(val) {
      if (!val || typeof val !== 'object') return val;
      if (window.__FlowBoxAdBlock && !window.__FlowBoxAdBlock.isEnabled()) return val;
      if ('adPlacements' in val || 'playerAds' in val || 'adSlots' in val ||
          'adBreakHeartbeatParams' in val || 'responseContext' in val) {
        var count = stripAds(val, 0);
        if (count > 0) reportBlocked(count);
      }
      return val;
    }

    var origParse = JSON.parse;
    JSON.parse = function(text, reviver) {
      var parsed = origParse.call(this, text, reviver);
      try {
        if (parsed && typeof parsed === 'object' && (!window.__FlowBoxAdBlock || window.__FlowBoxAdBlock.isEnabled())) {
          maybeCleanYouTubePayload(parsed);
        }
      } catch(e){}
      return parsed;
    };

    function hookGlobalProp(name) {
      try {
        var current = window[name];
        if (current && typeof current === 'object') maybeCleanYouTubePayload(current);
        var holder = current;
        Object.defineProperty(window, name, {
          configurable: true,
          get: function() { return holder; },
          set: function(v) {
            try { holder = maybeCleanYouTubePayload(v); } catch(e) { holder = v; }
          }
        });
      } catch(e){}
    }
    hookGlobalProp('ytInitialPlayerResponse');
    hookGlobalProp('ytInitialData');

    if (typeof Response !== 'undefined' && Response.prototype) {
      var origRespJson = Response.prototype.json;
      Response.prototype.json = function() {
        var respUrl = this.url || '';
        return origRespJson.call(this).then(function(data) {
          if (respUrl.indexOf('/youtubei/v1/') !== -1) {
            return maybeCleanYouTubePayload(data);
          }
          return data;
        });
      };
    }

    if (typeof XMLHttpRequest !== 'undefined' && XMLHttpRequest.prototype) {
      var origOpen = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function(method, url) {
        this.__fbUrl = typeof url === 'string' ? url : '';
        return origOpen.apply(this, arguments);
      };
      var origRespDesc = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'responseText');
      if (origRespDesc && origRespDesc.get) {
        Object.defineProperty(XMLHttpRequest.prototype, 'responseText', {
          configurable: true,
          get: function() {
            var raw = origRespDesc.get.call(this);
            if (this.__fbUrl && this.__fbUrl.indexOf('/youtubei/v1/') !== -1 &&
                (!window.__FlowBoxAdBlock || window.__FlowBoxAdBlock.isEnabled()) &&
                raw && (raw.indexOf('adPlacements') !== -1 || raw.indexOf('playerAds') !== -1 || raw.indexOf('adSlotRenderer') !== -1)) {
              try {
                var parsed = origParse.call(JSON, raw);
                maybeCleanYouTubePayload(parsed);
                return JSON.stringify(parsed);
              } catch(e){}
            }
            return raw;
          }
        });
      }
    }

    function injectAdCss() {
      if (!document || !document.head) return;
      if (document.getElementById('flowbox-yt-adblock-css')) return;
      var style = document.createElement('style');
      style.id = 'flowbox-yt-adblock-css';
      style.textContent = [
        'ytm-ad-slot-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-sparkles-text-search-renderer, ytm-companion-slot-renderer, ytm-in-feed-ad-layout-renderer, ytm-statement-banner-renderer, ytm-banner-promo-renderer, ytd-ad-slot-renderer, ytd-promoted-sparkles-web-renderer, ytd-display-ad-renderer, ytd-in-feed-ad-layout-renderer, ytd-banner-promo-renderer, #player-ads, #masthead-ad, .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-player-overlay-layout { display: none !important; }',
        'ytm-reel-video-renderer:has(ytm-ad-slot-renderer) { display: none !important; }'
      ].join('\n');
      document.head.appendChild(style);
    }

    function guardPlayerAds() {
      if (window.__FlowBoxAdBlock && !window.__FlowBoxAdBlock.isEnabled()) return;
      injectAdCss();
      var player = document.querySelector('.html5-video-player, #movie_player');
      if (player) {
        attachPlayerClassObserver(player);
        var video = player.querySelector('video') || document.querySelector('video');
        if (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')) {
          if (video) {
            if (!video.dataset.fbAdActive) {
              video.dataset.fbAdActive = '1';
              video.dataset.fbPrevMuted = video.muted ? '1' : '0';
              video.dataset.fbPrevRate = String(video.playbackRate || 1);
            }
            try { video.muted = true; } catch(e){}
            try { if (video.playbackRate < 16) video.playbackRate = 16; } catch(e){}
            try {
              if (isFinite(video.duration) && video.duration > 0.25 && video.duration <= 240 && video.currentTime < video.duration - 0.1) {
                video.currentTime = video.duration - 0.05;
                reportBlocked(1);
              }
            } catch(e){}
          }
          var skipSelectors = [
            '.ytp-skip-ad-button',
            '.ytp-ad-skip-button',
            '.ytp-ad-skip-button-modern',
            '.ytp-ad-skip-button-container button',
            'button[class*="ytp-ad-skip"]',
            '.ytp-ad-overlay-close-button'
          ];
          for (var s = 0; s < skipSelectors.length; s++) {
            var btn = document.querySelector(skipSelectors[s]);
            if (btn) {
              try { btn.click(); } catch(e){}
            }
          }
        } else if (video && video.dataset.fbAdActive === '1') {
          delete video.dataset.fbAdActive;
          try { video.muted = (video.dataset.fbPrevMuted === '1'); } catch(e){}
          try {
            var prevRate = parseFloat(video.dataset.fbPrevRate || '1');
            video.playbackRate = (isFinite(prevRate) && prevRate > 0 && prevRate < 16) ? prevRate : 1;
          } catch(e){}
        }
      }
    }

    function attachPlayerClassObserver(player) {
      if (!player || player.__fbClassObsAttached || !window.MutationObserver) return;
      player.__fbClassObsAttached = true;
      var obs = new MutationObserver(function() {
        guardPlayerAds();
      });
      obs.observe(player, { attributes: true, attributeFilter: ['class'] });
    }

    if (document.head) injectAdCss();
    document.addEventListener('DOMContentLoaded', guardPlayerAds);
    if (window.MutationObserver && document.documentElement) {
      var domObs = new MutationObserver(function() {
        var p = document.querySelector('.html5-video-player, #movie_player');
        if (p) {
          domObs.disconnect();
          attachPlayerClassObserver(p);
          guardPlayerAds();
        }
      });
      domObs.observe(document.documentElement, { childList: true, subtree: true });
    }
    setInterval(guardPlayerAds, 450);
  } catch(e){}
})();
"""

    const val GENERIC_COSMETIC_ADBLOCK_JS: String = """
(function(){
  try {
    if (window.__FlowBoxAdBlock && !window.__FlowBoxAdBlock.isEnabled()) return;
    if (!document) return;

    function reportBlocked(count) {
      try {
        if (count > 0 && window.__FlowBoxAdBlock && window.__FlowBoxAdBlock.reportBlocked) {
          window.__FlowBoxAdBlock.reportBlocked(count);
        }
      } catch(e){}
    }

    function ensureGenericStyle() {
      var target = document.head || document.documentElement;
      if (!target || document.getElementById('flowbox-generic-adblock-css')) return;
      var st = document.createElement('style');
      st.id = 'flowbox-generic-adblock-css';
      st.textContent = [
        'ins.adsbygoogle, .adsbygoogle, [id^="div-gpt-ad"], [id*="google_ads_iframe"], .taboola-widget, .OUTBRAIN,',
        '.ad-banner, .ad-box, .ad-container, .ad-float, .ad-footer, .ad-popup, .ad-overlay, .ad-wrap, .ads-box,',
        '[class*="float-ad"], [class*="floating-ad"], [class*="bottom-ad"], [class*="fixed-ad"], [class*="popup-ad"],',
        '[id*="float_ad"], [id*="bottom_ad"], [id*="ad_banner"], [id*="ad-banner"], [id*="pop_ad"],',
        'a[href*="exoclick.com"], a[href*="juicyads.com"], a[href*="clickadu.com"], a[href*="popads.net"],',
        'a[href*="tsyndicate.com"], a[href*="realsrv.com"], a[href*="adsterra.com"], a[href*="adspyglass.com"],',
        'a[href*="stripchat.com"], a[href*="chaturbate.com"], a[href*="bongacams.com"], a[href*="livejasmin.com"],',
        'a[href*="camsoda.com"], a[href*="xlovecam.com"],',
        'iframe[src*="doubleclick.net"], iframe[src*="googlesyndication"], iframe[src*="exoclick"], iframe[src*="juicyads"],',
        'iframe[src*="tsyndicate"], iframe[src*="realsrv"], iframe[src*="adsterra"], iframe[src*="stripchat"],',
        'iframe[src*="chaturbate"], iframe[src*="bongacams"], iframe[src*="livejasmin"]',
        '{ display: none !important; visibility: hidden !important; pointer-events: none !important; }'
      ].join('\n');
      target.appendChild(st);
    }
    ensureGenericStyle();

    if (!window.__flowboxWindowOpenHooked) {
      window.__flowboxWindowOpenHooked = true;
      var origOpen = window.open;
      window.open = function(url) {
        try {
          if (!window.__FlowBoxAdBlock || window.__FlowBoxAdBlock.isEnabled()) {
            var u = (url || '').toString().toLowerCase();
            if (!u || /exoclick|juicyads|clickadu|popads|popcash|propeller|tsyndicate|realsrv|adsterra|stripchat|chaturbate|bongacams|livejasmin|popunder|aclk/.test(u)) {
              reportBlocked(1);
              return null;
            }
          }
        } catch(e){}
        return origOpen ? origOpen.apply(this, arguments) : null;
      };
    }

    var AD_LINK_RE = /exoclick|juicyads|clickadu|popads|popcash|propeller|tsyndicate|realsrv|adsterra|adspyglass|stripchat|chaturbate|bongacams|livejasmin|camsoda|xlovecam|trafficstars|ero-advertising|hilltopads|adcash|clickadilla|(\/|^)(go|out|jump|click|redirect)\b|click\.php|go\.php/i;
    var AD_TOKEN_RE = /(^|[-_])(ad|ads|adv|banner|float[-_]?ad|bottom[-_]?ad|pop|promo|sponsor|live[-_]?ad|livecam)([-_]|$)/i;
    var AD_TEXT_RE = /直播|裸聊|約炮|娛樂城|賭場|澳門|真人|免費看|立即下載|點擊領取|廣告|sponsor|live\s*cam/i;

    function isProtectedContainer(el, rect, vw, vh) {
      if (!el || !el.tagName) return true;
      var tag = el.tagName.toUpperCase();
      if (tag === 'HTML' || tag === 'BODY' || tag === 'HEADER' || tag === 'NAV' || tag === 'MAIN') return true;
      // Only protect video containers if they are large primary players, not small bottom ad strips
      if (tag === 'VIDEO' && rect.height > vh * 0.35) return true;
      if (el.querySelector && el.querySelector('video') && rect.height > vh * 0.35 && rect.top < vh * 0.5) return true;
      return false;
    }

    function hasCloseButton(el) {
      if (!el || !el.querySelectorAll) return false;
      if (el.querySelector('[class*="close" i], [id*="close" i], [aria-label*="close" i], [aria-label*="關閉"]')) {
        return true;
      }
      var btns = el.querySelectorAll('button, span, a, div, i, svg');
      var max = Math.min(btns.length, 40);
      for (var i = 0; i < max; i++) {
        var t = (btns[i].textContent || '').trim();
        if (t === '×' || t === '✕' || t === '✖' || t === 'X' || t === 'x' || t === '關閉') {
          return true;
        }
      }
      return false;
    }

    function cleanFloatingAds() {
      try {
        if (window.__FlowBoxAdBlock && !window.__FlowBoxAdBlock.isEnabled()) return;
        ensureGenericStyle();
        if (!document.body) return;
        var vw = window.innerWidth || document.documentElement.clientWidth || 360;
        var vh = window.innerHeight || document.documentElement.clientHeight || 640;
        var nodes = document.body.querySelectorAll('div, section, aside, a, iframe, ins, footer, span, figure');
        var hiddenCount = 0;
        var limit = Math.min(nodes.length, 600);
        for (var i = 0; i < limit; i++) {
          var el = nodes[i];
          if (!el || el.dataset.fbAdHidden === '1') continue;
          var cs;
          try { cs = window.getComputedStyle(el); } catch(e) { continue; }
          if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) continue;
          if (cs.position !== 'fixed' && cs.position !== 'sticky') continue;

          var rect = el.getBoundingClientRect();
          if (rect.width < 150 || rect.height < 32) continue;
          if (rect.height > Math.min(280, vh * 0.42)) continue;
          if (isProtectedContainer(el, rect, vw, vh)) continue;

          var nearBottom = rect.bottom >= vh - 100 && rect.top >= vh * 0.4;
          var nearTop = rect.top <= 90 && rect.bottom <= vh * 0.45;
          if (!nearBottom && !nearTop) continue;

          var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).trim();
          var hasAdMeta = AD_TOKEN_RE.test(idCls);
          var hasAdHref = false;
          var hasExternalBlank = false;
          var links = el.tagName === 'A' ? [el] : el.querySelectorAll('a[href]');
          var curHost = (location.hostname || '').toLowerCase();
          for (var li = 0; li < links.length; li++) {
            var a = links[li];
            var href = a.getAttribute('href') || '';
            if (AD_LINK_RE.test(href)) { hasAdHref = true; break; }
            if (a.getAttribute('target') === '_blank' && /^https?:/i.test(href) && href.toLowerCase().indexOf(curHost) === -1) {
              hasExternalBlank = true;
            }
          }
          if (!hasAdHref && el.tagName === 'IFRAME') {
            var src = el.getAttribute('src') || '';
            if (AD_LINK_RE.test(src) || /ads|banner|live|promo/i.test(src)) hasAdHref = true;
          }

          var txt = (el.innerText || '').trim();
          var hasMedia = el.querySelectorAll('img, video, canvas, iframe').length > 0;
          var hasAdText = hasMedia && AD_TEXT_RE.test(txt) && txt.length < 120;
          var isBottomClosableBanner = nearBottom && hasMedia && rect.width >= vw * 0.5 && hasCloseButton(el) && !/cookie|隱私|privacy/i.test(txt);

          if (hasAdHref || (hasAdMeta && rect.width >= vw * 0.45) || hasAdText || isBottomClosableBanner || (nearBottom && hasExternalBlank && hasMedia)) {
            el.dataset.fbAdHidden = '1';
            el.style.setProperty('display', 'none', 'important');
            el.style.setProperty('visibility', 'hidden', 'important');
            el.style.setProperty('pointer-events', 'none', 'important');
            hiddenCount++;
          }
        }
        if (hiddenCount > 0) reportBlocked(hiddenCount);
      } catch(e){}
    }

    window.__fbCleanFloatingAds = cleanFloatingAds;
    cleanFloatingAds();

    if (!window.__flowboxAdPollInstalled) {
      window.__flowboxAdPollInstalled = true;
      var polls = 0;
      var pollTimer = setInterval(function() {
        polls++;
        cleanFloatingAds();
        if (polls >= 8) clearInterval(pollTimer);
      }, 1000);
      document.addEventListener('DOMContentLoaded', cleanFloatingAds);
    }

    if (!window.__flowboxGenericAdObs && window.MutationObserver && document.documentElement) {
      var timer = null;
      window.__flowboxGenericAdObs = new MutationObserver(function() {
        if (timer) return;
        timer = setTimeout(function() {
          timer = null;
          cleanFloatingAds();
        }, 250);
      });
      window.__flowboxGenericAdObs.observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['style', 'class']
      });
    }
  } catch(e){}
})();
"""

    const val GENERIC_COSMETIC_ADBLOCK_REMOVE_JS: String = """
(function(){
  if (!document) return;
  if (window.__flowboxGenericAdObs) {
    try { window.__flowboxGenericAdObs.disconnect(); } catch(e){}
    window.__flowboxGenericAdObs = null;
  }
  ['flowbox-yt-adblock-css', 'flowbox-generic-adblock-css'].forEach(function(id){
    var el = document.getElementById(id);
    if (el && el.parentNode) el.parentNode.removeChild(el);
  });
  var hidden = document.querySelectorAll('[data-fb-ad-hidden="1"]');
  for (var i = 0; i < hidden.length; i++) {
    hidden[i].style.removeProperty('display');
    hidden[i].style.removeProperty('visibility');
    delete hidden[i].dataset.fbAdHidden;
  }
})();
"""
}

/**
 * Pure Kotlin helpers for switching WebView between Mobile and Desktop User-Agent strings,
 * plus Google Sign-In UA compatibility & SPA URL deduplication.
 */
object BrowserUserAgentHelper {
    const val DESKTOP_CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val MOBILE_CHROME_FALLBACK_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    val GOOGLE_AUTH_HOSTS: Set<String> = setOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "myaccount.google.com",
        "apis.google.com",
        "gsi.gstatic.com",
        "ssl.gstatic.com",
        "www.gstatic.com",
        "oauth2.googleapis.com",
        "content.googleapis.com",
        "consent.google.com",
        "consent.youtube.com",
        "ogs.google.com",
        "gds.google.com",
        "families.google.com",
    )

    private val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+(?:\.\d+)*)""")
    private val WEBVIEW_WV_TOKEN_REGEX = Regex(""";\s*wv(?=\s*[;)])""", RegexOption.IGNORE_CASE)
    private val WEBVIEW_VERSION_TOKEN_REGEX = Regex("""Version/\d+(?:\.\d+)*\s+""", RegexOption.IGNORE_CASE)
    private val VOLATILE_SPA_PARAMS = setOf("t", "time_continue", "feature", "spm_id_from", "vd_source")

    fun isGoogleAuthHost(host: String?): Boolean {
        val normalized = host?.trim()?.lowercase(Locale.ROOT)?.removePrefix(".") ?: return false
        if (normalized.startsWith("accounts.google.")) return true
        return GOOGLE_AUTH_HOSTS.any { auth -> normalized == auth || normalized.endsWith(".$auth") }
    }

    fun isGoogleAuthUrl(url: String?): Boolean {
        val host = url?.let { DomainCookieHelper.extractHost(it) } ?: return false
        return isGoogleAuthHost(host)
    }

    fun extractChromeVersion(userAgent: String?): String =
        userAgent
            ?.let { CHROME_VERSION_REGEX.find(it)?.groupValues?.getOrNull(1) }
            ?.takeIf { it.isNotBlank() }
            ?: "131.0.0.0"

    fun buildGoogleAuthCompatibleUserAgent(mobileUserAgent: String?): String {
        val raw = mobileUserAgent?.trim().orEmpty()
        if (raw.isEmpty() || !raw.contains("Android", ignoreCase = true) || raw.contains("Windows NT", ignoreCase = true)) {
            return MOBILE_CHROME_FALLBACK_UA
        }
        return raw
            .replace(WEBVIEW_WV_TOKEN_REGEX, "")
            .replace(WEBVIEW_VERSION_TOKEN_REGEX, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    fun buildDesktopUserAgent(mobileUserAgent: String?): String {
        val version = extractChromeVersion(mobileUserAgent)
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version Safari/537.36"
    }

    fun resolveUserAgent(defaultMobileUserAgent: String, isDesktopMode: Boolean): String =
        if (isDesktopMode) {
            buildDesktopUserAgent(defaultMobileUserAgent)
        } else {
            defaultMobileUserAgent
        }

    fun resolveEffectiveUserAgent(
        defaultMobileUserAgent: String,
        isDesktopMode: Boolean,
        targetUrl: String?,
    ): String {
        if (isGoogleAuthUrl(targetUrl)) {
            return buildGoogleAuthCompatibleUserAgent(defaultMobileUserAgent)
        }
        return if (isDesktopMode) {
            buildDesktopUserAgent(defaultMobileUserAgent)
        } else {
            // Strip "; wv" and "Version/4.0" on mobile sites too so YouTube/Google never detects embedded WebView.
            buildGoogleAuthCompatibleUserAgent(defaultMobileUserAgent)
        }
    }

    fun isDesktopUserAgent(userAgent: String?): Boolean {
        val ua = userAgent?.trim().orEmpty()
        if (ua.isEmpty()) return false
        if (ua.contains("Android", ignoreCase = true) || ua.contains("Mobile", ignoreCase = true)) {
            return false
        }
        return ua.contains("Windows NT", ignoreCase = true) ||
            ua.contains("X11; Linux x86_64", ignoreCase = true) ||
            ua.contains("Macintosh", ignoreCase = true)
    }

    fun rewriteUrlForDesktopMode(
        url: String,
        isDesktopMode: Boolean,
        addYouTubeDesktopParam: Boolean = true,
    ): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || isGoogleAuthUrl(trimmed)) return trimmed
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return trimmed
        if (scheme != "http" && scheme != "https") return trimmed
        val host = uri.host?.lowercase(Locale.ROOT) ?: return trimmed

        val nextHost = when {
            isDesktopMode && host == "m.youtube.com" -> "www.youtube.com"
            !isDesktopMode && (host == "www.youtube.com" || host == "youtube.com") -> "m.youtube.com"
            isDesktopMode && host == "m.bilibili.com" -> "www.bilibili.com"
            !isDesktopMode && (host == "www.bilibili.com" || host == "bilibili.com") -> "m.bilibili.com"
            isDesktopMode && host == "m.facebook.com" -> "www.facebook.com"
            !isDesktopMode && (host == "www.facebook.com" || host == "facebook.com") -> "m.facebook.com"
            isDesktopMode && host == "m.twitch.tv" -> "www.twitch.tv"
            !isDesktopMode && (host == "www.twitch.tv" || host == "twitch.tv") -> "m.twitch.tv"
            else -> host
        }

        val isYouTubeSite = nextHost == "www.youtube.com" || nextHost == "m.youtube.com" || nextHost == "youtube.com"
        val rawQuery = uri.rawQuery
        val nextQuery = if (isYouTubeSite) {
            val params = rawQuery
                ?.split('&')
                ?.filter { it.isNotBlank() }
                ?.filterNot { param ->
                    val key = param.substringBefore('=').lowercase(Locale.ROOT)
                    key == "app" || key == "persist_app"
                }
                ?.toMutableList()
                ?: mutableListOf()
            if (isDesktopMode && addYouTubeDesktopParam) {
                params += "app=desktop"
            }
            params.takeIf { it.isNotEmpty() }?.joinToString("&")
        } else {
            rawQuery
        }

        if (nextHost == host && nextQuery == rawQuery) {
            return trimmed
        }

        return runCatching {
            URI(
                uri.scheme,
                uri.rawUserInfo,
                nextHost,
                uri.port,
                uri.rawPath,
                nextQuery,
                uri.rawFragment,
            ).toString()
        }.getOrDefault(trimmed)
    }

    enum class YouTubeNavTab(val label: String) {
        HOME("首頁"),
        SHORTS("Shorts"),
        SUBSCRIPTIONS("訂閱內容"),
        NOTIFICATIONS("通知"),
        YOU("個人中心"),
    }

    fun isYouTubeUrl(url: String?): Boolean {
        val trimmed = url?.trim() ?: return false
        val host = runCatching { URI(trimmed).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
        if (host == "accounts.youtube.com" || host == "studio.youtube.com") return false
        return host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be"
    }

    fun isYouTubeWatchOrShortsUrl(url: String?): Boolean {
        if (!isYouTubeUrl(url)) return false
        val trimmed = url?.trim() ?: return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (host == "youtu.be") {
            return uri.rawPath?.trim('/')?.isNotEmpty() == true
        }
        val path = uri.rawPath?.lowercase(Locale.ROOT).orEmpty()
        if (path.startsWith("/watch") || path.startsWith("/shorts/") || path.startsWith("/live/")) {
            return true
        }
        val query = uri.rawQuery.orEmpty()
        return query.split('&').any { it.startsWith("v=", ignoreCase = true) && it.length > 2 }
    }

    fun youtubeTabTargetUrl(tab: YouTubeNavTab, isDesktopMode: Boolean): String {
        val base = if (isDesktopMode) "https://www.youtube.com" else "https://m.youtube.com"
        val suffix = if (isDesktopMode) "?app=desktop" else ""
        return when (tab) {
            YouTubeNavTab.HOME -> "$base/$suffix"
            YouTubeNavTab.SHORTS -> "$base/shorts$suffix"
            YouTubeNavTab.SUBSCRIPTIONS -> "$base/feed/subscriptions$suffix"
            YouTubeNavTab.NOTIFICATIONS -> "$base/notifications$suffix"
            YouTubeNavTab.YOU -> if (isDesktopMode) "$base/feed/you$suffix" else "$base/feed/library"
        }
    }

    fun detectActiveYouTubeTab(url: String?): YouTubeNavTab {
        val path = runCatching { URI(url?.trim().orEmpty()).rawPath?.lowercase(Locale.ROOT) }
            .getOrNull()
            .orEmpty()
        return when {
            path.startsWith("/shorts") -> YouTubeNavTab.SHORTS
            path.startsWith("/feed/subscriptions") -> YouTubeNavTab.SUBSCRIPTIONS
            path.startsWith("/notifications") -> YouTubeNavTab.NOTIFICATIONS
            path.startsWith("/feed/you") ||
                path.startsWith("/feed/library") ||
                path.startsWith("/feed/history") ||
                path.startsWith("/account") -> YouTubeNavTab.YOU
            else -> YouTubeNavTab.HOME
        }
    }

    fun appendSeekSecondsToYouTubeUrl(url: String, seekSeconds: Long): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || seekSeconds <= 0L || !isYouTubeUrl(trimmed)) return trimmed
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val filtered = uri.rawQuery
            ?.split('&')
            ?.filter { it.isNotBlank() }
            ?.filterNot { it.substringBefore('=').equals("t", ignoreCase = true) }
            ?.toMutableList()
            ?: mutableListOf()
        filtered += "t=${seekSeconds}s"
        return runCatching {
            URI(
                uri.scheme,
                uri.rawUserInfo,
                uri.host,
                uri.port,
                uri.rawPath,
                filtered.joinToString("&"),
                uri.rawFragment,
            ).toString()
        }.getOrDefault(trimmed)
    }

    fun normalizeSpaPageKey(url: String?): String {
        val trimmed = url?.trim()?.substringBefore('#').orEmpty()
        if (trimmed.isEmpty()) return ""
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val cleanQuery = parsed.rawQuery
            ?.split('&')
            ?.filterNot { param ->
                val key = param.substringBefore('=').lowercase(Locale.ROOT)
                key in VOLATILE_SPA_PARAMS || key.startsWith("utm_")
            }
            ?.joinToString("&")
            ?.takeIf { it.isNotBlank() }
        return buildString {
            append(parsed.scheme?.lowercase(Locale.ROOT).orEmpty())
            append("://")
            append(parsed.host?.lowercase(Locale.ROOT).orEmpty())
            if (parsed.port != -1) append(':').append(parsed.port)
            append(parsed.rawPath.orEmpty())
            if (cleanQuery != null) append('?').append(cleanQuery)
        }
    }

    /**
     * Prevents YouTube / web players from auto-pausing when the app goes to background or screen locks.
     */
    const val BACKGROUND_MEDIA_KEEPALIVE_JS: String = """
(function(){
  try {
    if (window.__flowboxBgMediaKeepAliveInstalled) return;
    window.__flowboxBgMediaKeepAliveInstalled = true;
    try { Object.defineProperty(document, 'hidden', { configurable: true, get: function(){ return false; } }); } catch(e){}
    try { Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function(){ return false; } }); } catch(e){}
    try { Object.defineProperty(document, 'visibilityState', { configurable: true, get: function(){ return 'visible'; } }); } catch(e){}
    try { document.hasFocus = function(){ return true; }; } catch(e){}
    var blockEvent = function(ev) {
      try {
        var hasPlayingMedia = Array.prototype.some.call(document.querySelectorAll('video, audio'), function(m){ return !m.paused; });
        if (hasPlayingMedia) {
          ev.stopImmediatePropagation();
          ev.stopPropagation();
        }
      } catch(e){}
    };
    document.addEventListener('visibilitychange', blockEvent, true);
    document.addEventListener('webkitvisibilitychange', blockEvent, true);
    document.addEventListener('freeze', blockEvent, true);
    window.addEventListener('pagehide', blockEvent, true);
    window.addEventListener('blur', blockEvent, true);
  } catch(e){}
})();
"""
}
