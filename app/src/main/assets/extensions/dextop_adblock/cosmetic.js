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
    ytd-promoted-sparkles-web-renderer,
    ytd-display-ad-renderer,
    #player-ads,
    .ytp-ad-overlay-container,
    .ytp-ad-module,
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
      })
      .catch(() => {});
  } catch (e) {
    // Extension context unavailable
  }
})();
