(function () {
  const STYLE_ID = "dextop-adshield-cosmetic";
  const ID_STYLE_ID = "dextop-adshield-cosmetic-id";
  const ABP_GENERIC_STYLE_ID = "dextop-adshield-abp-generic";
  const ABP_SITE_STYLE_ID = "dextop-adshield-abp-site";
  const SHORTS_STYLE_ID = "dextop-yt-shorts-cosmetic";

  const COSMETIC_CSS = `
    ins.adsbygoogle,
    [id^="div-gpt-ad"],
    [id^="google_ads_iframe"],
    iframe[src*="doubleclick.net"],
    iframe[src*="googlesyndication.com"],
    iframe[id^="aswift_"],
    .OUTBRAIN,
    [data-widget-id^="outbrain"],
    .taboola,
    [id^="taboola-"],
    [class*="taboola"],
    amp-ad,
    amp-sticky-ad,
    ytd-ad-slot-renderer,
    ytd-in-feed-ad-layout-renderer,
    ytd-banner-promo-renderer,
    ytd-statement-banner-renderer,
    ytd-brand-video-singleton-renderer,
    ytd-promoted-sparkles-web-renderer,
    ytd-promoted-sparkles-text-search-renderer,
    ytd-display-ad-renderer,
    ytd-companion-slot-renderer,
    ytd-action-companion-ad-renderer,
    ytd-enforcement-message-view-model,
    ytm-promoted-sparkles-web-renderer,
    ytm-companion-slot-renderer,
    ad-slot-renderer,
    #masthead-ad,
    #player-ads,
    .ytp-ad-overlay-container,
    .ytp-ad-text-overlay,
    .ytp-ad-module,
    .ytd-mealbar-promo-renderer,
    [target-id="engagement-panel-ads"],
    [data-ad-slot],
    [data-ad-unit],
    [aria-label="Advertisement"],
    .sponsored-ad,
    .ad-container,
    .ad-banner,
    .banner-ad,
    .banner-ad-container,
    .ad-event,
    div:has(> a[rel~="sponsored"]),
    aside:has(> a[rel~="sponsored"]),
    li:has(> a[rel~="sponsored"]),
    iframe[src*="adtng.com"],
    iframe[src*="sadbaguette.com"],
    iframe[src*="velvetloom.net"],
    iframe[src*="clickadu."],
    iframe[src*="/ads/cl.html"] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      pointer-events: none !important;
    }
  `;

  // Indonesian portal, streaming, and blog ad/popup cosmetic containers
  const INDONESIAN_COSMETIC_CSS = `
    [id*="ScriptRoot"],
    .mgid-widget,
    .dable-widget,
    [id^="dablewidget_"],
    .ads-detik,
    .kly-ads,
    .kompas-ads,
    .tribun-ads,
    .billboard-ad,
    .parallax-ads,
    .floating-ads,
    .sticky-ads,
    .popup-ads,
    .slot-iklan,
    .iklan-banner,
    .banner-iklan,
    .iklan_top,
    .iklan_bottom,
    .iklan-tengah,
    #iklan-melayang,
    #iklan-footer,
    #leaderboard-ads,
    .banner_top,
    .banner_bottom,
    .iklan,
    [class^="iklan"],
    [id^="iklan"],
    [class^="banner_iklan"],
    .bloxkln,
    .box_item_ads,
    .box_item_ads_popup,
    .ads-460,
    .ads-720,
    iframe[src*="mgid.com"],
    iframe[src*="dable.io"],
    iframe[src*="innity."],
    iframe[src*="adsterra"],
    iframe[src*="ads.desustream.com"] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      pointer-events: none !important;
    }
  `;

  // Brave yt-shorts.txt rules (https://github.com/brave/adblock-lists/blob/master/brave-lists/yt-shorts.txt)
  const YT_SHORTS_COSMETIC_CSS = `
    ytd-rich-section-renderer:has(a[href^="/shorts/"]),
    ytm-reel-shelf-renderer,
    .ytLockupViewModelWrapper:has(a[href^="/shorts/"]),
    ytd-reel-shelf-renderer:has(a[href^="/shorts/"]),
    ytd-reel-shelf-renderer,
    .media-item-thumbnail-container[aria-hidden][href^="/shorts/"],
    ytm-media-item:has(a[href^="/shorts/"]),
    ytd-video-renderer:has(a[href^="/shorts/"]),
    ytd-video-renderer > .ytd-video-renderer:has(a[href^="/shorts/"]),
    ytd-rich-item-renderer:has(a[href^="/shorts/"]),
    ytd-grid-video-renderer:has(a[href^="/shorts/"]),
    .rich-section-content.fresh-feeds-dismissals,
    #items.yt-horizontal-list-renderer > ytd-reel-item-renderer,
    ytd-reel-item-renderer,
    .pivot-shorts.pivot-bar-item-tab,
    .yt-simple-endpoint[title="Shorts"],
    ytd-guide-entry-renderer:has(> a[title="Shorts"]),
    ytd-mini-guide-entry-renderer:has(> a[title="Shorts"]),
    .ytGridShelfViewModelHost,
    ytm-shorts-lockup-view-model-v2,
    ytm-shorts-lockup-view-model,
    .big-shorts-singleton,
    [is-shorts] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      pointer-events: none !important;
    }
  `;

  let shortsBlockerActive = false;
  let shortsScanTimer = null;

  function isYoutubePageHost() {
    return /(^|\.)(youtube\.com|youtube-nocookie\.com)$/i.test(window.location.hostname || "");
  }

  function applyYoutubeShortsProceduralFilters() {
    if (!shortsBlockerActive || !isYoutubePageHost()) return;
    try {
      const shelfCandidates = document.querySelectorAll(
        ".ytGridShelfViewModelHost, .ytd-rich-shelf-renderer, ytd-rich-section-renderer, ytm-rich-section-renderer, .rich-section-content"
      );
      for (const el of shelfCandidates) {
        if (!el || el.dataset.dextopShortsHidden === "1") continue;
        if (el.querySelector('a[href^="/shorts/"]')) {
          el.style.setProperty("display", "none", "important");
          el.dataset.dextopShortsHidden = "1";
          continue;
        }
        const headerEl = el.querySelector("#title-text, #title, .shelf-title, h2");
        if (headerEl && /^\s*Shorts\s*$/i.test(headerEl.textContent || "")) {
          el.style.setProperty("display", "none", "important");
          el.dataset.dextopShortsHidden = "1";
        }
      }

      const tabLabels = document.querySelectorAll(
        "yt-tab-shape.ytTabShapeHostClickable.ytTabShapeHost > .ytTabShapeTab"
      );
      for (const label of tabLabels) {
        if (!label || !/\bShorts\b/i.test((label.textContent || "").trim())) continue;
        const tabHost = label.closest("yt-tab-shape") || label;
        tabHost.style.setProperty("display", "none", "important");
      }
    } catch (e) {}
  }

  function scheduleYoutubeShortsScan() {
    if (!shortsBlockerActive || !isYoutubePageHost()) return;
    clearTimeout(shortsScanTimer);
    shortsScanTimer = setTimeout(applyYoutubeShortsProceduralFilters, 80);
  }

  function parseEventDetail(ev) {
    const raw = ev && ev.detail;
    if (!raw) return null;
    if (typeof raw === "string") {
      try {
        return JSON.parse(raw);
      } catch (e) {
        return null;
      }
    }
    if (typeof raw === "object") return raw;
    return null;
  }

  function dispatchBridgeEvent(name, payload) {
    try {
      // Pass serialized JSON string so Gecko Xray wrappers never block MAIN-world property reads.
      window.dispatchEvent(
        new CustomEvent(name, {
          detail: JSON.stringify(payload)
        })
      );
    } catch (e) {}
  }

  function extractYoutubeVideoId(rawUrl) {
    try {
      const u = new URL(rawUrl || window.location.href);
      if (!/(^|\.)(youtube\.com|youtube-nocookie\.com)$/i.test(u.hostname)) return "";
      const v = u.searchParams.get("v");
      if (v && /^[a-zA-Z0-9_-]{11}$/.test(v)) return v;
      const m = u.pathname.match(/^\/(shorts|embed|live|v)\/([a-zA-Z0-9_-]{11})/);
      if (m) return m[2];
    } catch (e) {}
    return "";
  }

  function injectStyle(id, css) {
    const attach = () => {
      if (document.getElementById(id)) return;
      const target = document.head || document.documentElement;
      if (!target) return false;
      const style = document.createElement("style");
      style.id = id;
      style.textContent = css;
      target.appendChild(style);
      return true;
    };
    if (!attach()) {
      document.addEventListener("DOMContentLoaded", attach, { once: true });
    }
  }

  function fetchAndDispatchSponsorBlock(videoId) {
    if (!videoId) return;
    try {
      browser.runtime
        .sendMessage({
          type: "fetchSponsorBlock",
          videoId,
          host: window.location.hostname || ""
        })
        .then((res) => {
          dispatchBridgeEvent(
            "dextop-sb-segments",
            res || { enabled: false, videoId, segments: [] }
          );
        })
        .catch(() => {});
    } catch (e) {}
  }

  window.addEventListener("dextop-yt-ad-blocked", (ev) => {
    const detail = parseEventDetail(ev);
    try {
      browser.runtime
        .sendMessage({
          type: "scriptletBlocked",
          pageHost: window.location.hostname || "",
          blockedHost: (detail && detail.host) || "youtube-ad-scriptlet"
        })
        .catch(() => {});
    } catch (e) {}
  });

  window.addEventListener("dextop-sb-fetch", (ev) => {
    const detail = parseEventDetail(ev);
    const videoId = detail && detail.videoId;
    if (!videoId) return;
    fetchAndDispatchSponsorBlock(videoId);
  });

  window.addEventListener("dextop-fp-blocked", (ev) => {
    const detail = parseEventDetail(ev);
    try {
      browser.runtime
        .sendMessage({
          type: "fingerprintingBlocked",
          pageHost: window.location.hostname || "",
          vector: (detail && detail.vector) || "fp-shield"
        })
        .catch(() => {});
    } catch (e) {}
  });

  let debugLoggingEnabled = null;
  const pendingDebugEvents = [];
  const debugHost = window.location.hostname || "";
  const debugIsTop = (() => {
    try {
      return window === window.top;
    } catch (e) {
      return false;
    }
  })();

  function sendIsolatedWebDebug(category, message) {
    try {
      browser.runtime
        .sendMessage({
          type: "webDebugEvent",
          category: String(category || "JS"),
          message: String(message || "").slice(0, 1200)
        })
        .catch(() => {});
    } catch (e) {}
  }

  function emitIsolatedWebDebug(category, message) {
    if (debugLoggingEnabled === false) return;
    const formatted = `[${debugHost}${debugIsTop ? "" : ":frame"}] ${String(message || "").slice(0, 1000)}`;
    if (debugLoggingEnabled === null) {
      if (pendingDebugEvents.length < 30) {
        pendingDebugEvents.push({ category, message: formatted });
      }
      return;
    }
    sendIsolatedWebDebug(category, formatted);
  }

  document.addEventListener("securitypolicyviolation", (ev) => {
    emitIsolatedWebDebug(
      "CSP",
      `directive=${ev.violatedDirective} blocked=${ev.blockedURI} src=${ev.sourceFile}:${ev.lineNumber}`
    );
  });

  window.addEventListener("error", (ev) => {
    emitIsolatedWebDebug("JS_ERR", `${ev.message || "error"} @ ${ev.filename || ""}:${ev.lineno || 0}`);
  });

  window.addEventListener("unhandledrejection", (ev) => {
    let reasonText = "unknown";
    try {
      const r = ev && ev.reason;
      if (r instanceof Error) reasonText = `${r.name}: ${r.message}`;
      else if (typeof r === "string") reasonText = r;
      else reasonText = JSON.stringify(r);
    } catch (e) {
      reasonText = String(ev && ev.reason);
    }
    emitIsolatedWebDebug("PROMISE_REJ", String(reasonText || "").slice(0, 500));
  });

  window.addEventListener("dextop-web-debug", (ev) => {
    const detail = parseEventDetail(ev);
    if (!detail || !detail.message) return;
    try {
      browser.runtime
        .sendMessage({
          type: "webDebugEvent",
          category: String(detail.category || "JS"),
          message: String(detail.message || "")
        })
        .catch(() => {});
    } catch (e) {}
  });

  try {
    browser.runtime
      .sendMessage({
        type: "getCosmeticState",
        host: window.location.hostname || ""
      })
      .then((res) => {
        debugLoggingEnabled = Boolean(res && res.debugLoggingEnabled);
        if (debugLoggingEnabled) {
          for (const item of pendingDebugEvents) {
            sendIsolatedWebDebug(item.category, item.message);
          }
        }
        pendingDebugEvents.length = 0;
        if (res && res.active) {
          injectStyle(STYLE_ID, COSMETIC_CSS);
          if (res.indonesianEnabled) {
            injectStyle(ID_STYLE_ID, INDONESIAN_COSMETIC_CSS);
          }
          if (res.genericCss) {
            injectStyle(ABP_GENERIC_STYLE_ID, res.genericCss);
          }
          if (res.siteCss) {
            injectStyle(ABP_SITE_STYLE_ID, res.siteCss);
          }
        }
        if (res && res.blockYoutubeShorts && isYoutubePageHost()) {
          shortsBlockerActive = true;
          injectStyle(SHORTS_STYLE_ID, YT_SHORTS_COSMETIC_CSS);
          applyYoutubeShortsProceduralFilters();
          window.addEventListener("yt-navigate-finish", scheduleYoutubeShortsScan);
          document.addEventListener("DOMContentLoaded", scheduleYoutubeShortsScan, { once: true });
          try {
            const shortsObserver = new MutationObserver(scheduleYoutubeShortsScan);
            const target = document.documentElement || document;
            shortsObserver.observe(target, { childList: true, subtree: true });
          } catch (e) {}
        }
        const enabled = Boolean(res && res.enabled !== false);
        if (!enabled) return;
        const sponsorBlockEnabled = !(res && res.sponsorBlockEnabled === false);
        dispatchBridgeEvent("dextop-adshield-state", {
          enabled,
          sponsorBlockEnabled,
          sponsorBlockCategories: (res && res.sponsorBlockCategories) || []
        });
        dispatchBridgeEvent("dextop-privacy-state", {
          stealthMode: !(res && res.stealthMode === false),
          fingerprintingMode: (res && res.fingerprintingMode) || "STANDARD",
          preventLanguageFingerprinting: !(res && res.preventLanguageFingerprinting === false),
          reducedLanguageTag: (res && res.reducedLanguageTag) || ""
        });
        if (enabled && sponsorBlockEnabled) {
          const initialVid = extractYoutubeVideoId(window.location.href);
          if (initialVid) {
            fetchAndDispatchSponsorBlock(initialVid);
          }
        }
      })
      .catch(() => {});
  } catch (e) {
    // Extension context unavailable
  }

  let lastReportedFavicon = "";
  let faviconTimer = null;

  function extractBestFaviconUrl() {
    if (!window.location || !/^https?:$/i.test(window.location.protocol)) return "";
    const links = Array.from(
      document.querySelectorAll(
        'link[rel~="icon"], link[rel="shortcut icon"], link[rel="apple-touch-icon"]'
      )
    );
    let bestHref = "";
    let bestScore = -1;
    for (const link of links) {
      const href = link && link.href;
      if (!href) continue;
      const cleanPath = href.split("?")[0].toLowerCase();
      if (cleanPath.endsWith(".svg") || href.startsWith("data:image/svg")) continue;
      let score = 10;
      const rel = (link.getAttribute("rel") || "").toLowerCase();
      if (rel.includes("icon") && !rel.includes("apple")) score += 20;
      if (cleanPath.endsWith(".png") || href.startsWith("data:image/png")) score += 15;
      const sizes = link.getAttribute("sizes") || "";
      const m = sizes.match(/(\d+)\s*x\s*(\d+)/i);
      if (m) {
        const px = Number(m[1]) || 0;
        score += px >= 32 && px <= 128 ? 25 : 5;
      }
      if (score > bestScore) {
        bestScore = score;
        bestHref = href;
      }
    }
    return bestHref || `${window.location.origin}/favicon.ico`;
  }

  function scheduleFaviconReport() {
    if (window !== window.top) return;
    clearTimeout(faviconTimer);
    faviconTimer = setTimeout(() => {
      try {
        const iconUrl = extractBestFaviconUrl();
        const pageUrl = window.location.href || "";
        const sig = `${pageUrl}|${iconUrl}`;
        if (!iconUrl || sig === lastReportedFavicon) return;
        lastReportedFavicon = sig;
        browser.runtime
          .sendMessage({ type: "reportFavicon", pageUrl, iconUrl })
          .catch(() => {});
      } catch (e) {}
    }, 180);
  }

  if (window === window.top) {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", scheduleFaviconReport, { once: true });
    } else {
      scheduleFaviconReport();
    }
    window.addEventListener("load", scheduleFaviconReport, { once: true });
    window.addEventListener("yt-navigate-finish", scheduleFaviconReport);
    try {
      const attachHeadObserver = () => {
        if (!document.head) return false;
        const iconObserver = new MutationObserver(() => {
          scheduleFaviconReport();
        });
        iconObserver.observe(document.head, { childList: true });
        return true;
      };
      if (!attachHeadObserver() && document.documentElement) {
        const waitHead = new MutationObserver(() => {
          if (attachHeadObserver()) {
            waitHead.disconnect();
          }
        });
        waitHead.observe(document.documentElement, { childList: true });
      }
    } catch (e) {}
  }
})();
