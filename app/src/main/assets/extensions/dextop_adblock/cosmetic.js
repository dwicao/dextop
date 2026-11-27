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

  function injectStyle(id, css) {
    if (document.getElementById(id)) return;
    const style = document.createElement("style");
    style.id = id;
    style.textContent = css;
    const target = document.head || document.documentElement;
    if (target) {
      target.appendChild(style);
    }
  }

  window.addEventListener("dextop-yt-ad-blocked", (ev) => {
    try {
      browser.runtime
        .sendMessage({
          type: "scriptletBlocked",
          pageHost: window.location.hostname || "",
          blockedHost: (ev && ev.detail && ev.detail.host) || "youtube-ad-scriptlet"
        })
        .catch(() => {});
    } catch (e) {}
  });

  window.addEventListener("dextop-sb-fetch", (ev) => {
    const videoId = ev && ev.detail && ev.detail.videoId;
    if (!videoId) return;
    try {
      browser.runtime
        .sendMessage({
          type: "fetchSponsorBlock",
          videoId,
          host: window.location.hostname || ""
        })
        .then((res) => {
          window.dispatchEvent(
            new CustomEvent("dextop-sb-segments", {
              detail: res || { enabled: false, videoId, segments: [] }
            })
          );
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
        if (res && res.active) {
          injectStyle(STYLE_ID, COSMETIC_CSS);
          if (res.indonesianEnabled) {
            injectStyle(ID_STYLE_ID, INDONESIAN_COSMETIC_CSS);
          }
        }
        window.dispatchEvent(
          new CustomEvent("dextop-adshield-state", {
            detail: {
              enabled: !(res && res.enabled === false),
              sponsorBlockEnabled: !(res && res.sponsorBlockEnabled === false),
              sponsorBlockCategories: (res && res.sponsorBlockCategories) || []
            }
          })
        );
      })
      .catch(() => {});
  } catch (e) {
    // Extension context unavailable
  }
})();
