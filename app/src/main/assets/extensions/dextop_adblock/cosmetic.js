(function () {
  const STYLE_ID = "dextop-adshield-cosmetic";
  const ID_STYLE_ID = "dextop-adshield-cosmetic-id";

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
    .ad-banner {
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
    [class^="iklan-"],
    [id^="iklan-"],
    [id^="iklan_"],
    [class^="banner_iklan"],
    iframe[src*="mgid.com"],
    iframe[src*="dable.io"],
    iframe[src*="innity."],
    iframe[src*="adsterra"] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      pointer-events: none !important;
    }
  `;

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

  try {
    browser.runtime
      .sendMessage({
        type: "getCosmeticState",
        host: window.location.hostname || ""
      })
      .then((res) => {
        if (res && res.active) {
          injectStyle(STYLE_ID, COSMETIC_CSS);
          if (res.indonesianEnabled) {
            injectStyle(ID_STYLE_ID, INDONESIAN_COSMETIC_CSS);
          }
        }
        const enabled = !(res && res.enabled === false);
        const sponsorBlockEnabled = !(res && res.sponsorBlockEnabled === false);
        dispatchBridgeEvent("dextop-adshield-state", {
          enabled,
          sponsorBlockEnabled,
          sponsorBlockCategories: (res && res.sponsorBlockCategories) || []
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

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", scheduleFaviconReport, { once: true });
  } else {
    scheduleFaviconReport();
  }
  window.addEventListener("load", scheduleFaviconReport, { once: true });
  window.addEventListener("yt-navigate-finish", scheduleFaviconReport);
  try {
    const iconObserver = new MutationObserver((mutations) => {
      for (const m of mutations) {
        if (m.target && m.target.nodeName === "HEAD") {
          scheduleFaviconReport();
          break;
        }
      }
    });
    const root = document.documentElement;
    if (root) {
      iconObserver.observe(root, { childList: true, subtree: true });
    }
  } catch (e) {}
})();
