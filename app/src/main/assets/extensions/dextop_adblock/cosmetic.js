(function () {
  const STYLE_ID = "dextop-adshield-cosmetic";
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

  function injectStyle() {
    if (document.getElementById(STYLE_ID)) return;
    const style = document.createElement("style");
    style.id = STYLE_ID;
    style.textContent = COSMETIC_CSS;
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

  try {
    browser.runtime
      .sendMessage({
        type: "getCosmeticState",
        host: window.location.hostname || ""
      })
      .then((res) => {
        if (res && res.active) {
          injectStyle();
        }
        window.dispatchEvent(
          new CustomEvent("dextop-adshield-state", {
            detail: { enabled: !(res && res.enabled === false) }
          })
        );
      })
      .catch(() => {});
  } catch (e) {
    // Extension context unavailable
  }
})();
