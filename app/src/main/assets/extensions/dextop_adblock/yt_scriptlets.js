// Executed in MAIN world at document_start on YouTube domains.
// Implements Brave / uBlock Origin style JSON pruning, property traps, and ad-skip fallback.
(function () {
  if (window.__dextopYtAdShieldInstalled) return;
  window.__dextopYtAdShieldInstalled = true;

  let shieldActive = true;

  window.addEventListener("dextop-adshield-state", (ev) => {
    if (ev && ev.detail && typeof ev.detail.enabled === "boolean") {
      shieldActive = ev.detail.enabled;
    }
  });

  const AD_KEYS = new Set([
    "adPlacements",
    "playerAds",
    "adSlots",
    "adBreakHeartbeatParams",
    "adBreakParams",
    "adInfoRenderer",
    "adSlotRenderer",
    "inFeedAdLayoutRenderer",
    "promotedSparklesWebRenderer",
    "promotedSparklesTextSearchRenderer",
    "promotedVideoRenderer",
    "displayAdRenderer",
    "compactPromotedVideoRenderer",
    "bannerPromoRenderer",
    "statementBannerRenderer",
    "brandVideoSingletonRenderer",
    "companionAdRenderer",
    "actionCompanionAdRenderer",
    "enforcementMessageViewModel",
    "upsellDialogRenderer"
  ]);

  function reportBlocked(label) {
    try {
      window.dispatchEvent(
        new CustomEvent("dextop-yt-ad-blocked", {
          detail: { host: label || "youtube-ad-scriptlet" }
        })
      );
    } catch (e) {}
  }

  function pruneAds(node, depth = 0) {
    if (!shieldActive || !node || typeof node !== "object" || depth > 22) return 0;
    let removed = 0;

    if (Array.isArray(node)) {
      for (let i = node.length - 1; i >= 0; i--) {
        const item = node[i];
        if (item && typeof item === "object") {
          let isAdItem = false;
          for (const key of AD_KEYS) {
            if (Object.prototype.hasOwnProperty.call(item, key)) {
              isAdItem = true;
              break;
            }
          }
          if (isAdItem) {
            node.splice(i, 1);
            removed++;
            continue;
          }
          removed += pruneAds(item, depth + 1);
        }
      }
      return removed;
    }

    for (const key of Object.keys(node)) {
      if (AD_KEYS.has(key)) {
        if (Array.isArray(node[key])) {
          if (node[key].length > 0) removed += node[key].length;
          node[key] = [];
        } else {
          delete node[key];
          removed++;
        }
      } else if (key === "playbackTracking" && node[key] && typeof node[key] === "object") {
        delete node[key].ptrackingUrl;
        delete node[key].atrUrl;
      } else {
        removed += pruneAds(node[key], depth + 1);
      }
    }
    return removed;
  }

  // 1) Property traps for inline initial payloads (ytInitialPlayerResponse / ytInitialData)
  function trapGlobalObject(propName) {
    let internalValue = window[propName];
    if (internalValue && typeof internalValue === "object") {
      if (pruneAds(internalValue) > 0) reportBlocked("youtube-initial-payload");
    }
    try {
      Object.defineProperty(window, propName, {
        configurable: true,
        enumerable: true,
        get() {
          return internalValue;
        },
        set(val) {
          if (shieldActive && val && typeof val === "object") {
            if (pruneAds(val) > 0) reportBlocked("youtube-initial-payload");
          }
          internalValue = val;
        }
      });
    } catch (e) {}
  }

  trapGlobalObject("ytInitialPlayerResponse");
  trapGlobalObject("ytInitialData");

  // 2) JSON.parse hook (uBO json-prune equivalent for embedded & XHR JSON payloads)
  const origJsonParse = JSON.parse;
  JSON.parse = function (...args) {
    const parsed = origJsonParse.apply(this, args);
    if (shieldActive && parsed && typeof parsed === "object") {
      if (
        Object.prototype.hasOwnProperty.call(parsed, "adPlacements") ||
        Object.prototype.hasOwnProperty.call(parsed, "playerAds") ||
        Object.prototype.hasOwnProperty.call(parsed, "adSlots") ||
        Object.prototype.hasOwnProperty.call(parsed, "contents") ||
        Object.prototype.hasOwnProperty.call(parsed, "onResponseReceivedActions") ||
        Object.prototype.hasOwnProperty.call(parsed, "playerResponse")
      ) {
        if (pruneAds(parsed) > 0) reportBlocked("youtube-json-parse");
      }
    }
    return parsed;
  };

  // 3) Response.prototype.json hook for fetch() consumers
  if (typeof Response !== "undefined" && Response.prototype && Response.prototype.json) {
    const origResponseJson = Response.prototype.json;
    Response.prototype.json = function (...args) {
      return origResponseJson.apply(this, args).then((data) => {
        if (shieldActive && data && typeof data === "object") {
          if (pruneAds(data) > 0) reportBlocked("youtube-fetch-json");
        }
        return data;
      });
    };
  }

  // 4) Fallback DOM/Player ad-skip & anti-adblock popup guard
  function sweepAdPlayerAndPopups() {
    if (!shieldActive) return;

    const skipSelectors = [
      ".ytp-skip-ad-button",
      ".ytp-ad-skip-button",
      ".ytp-ad-skip-button-modern",
      ".ytp-ad-overlay-close-button"
    ];
    for (const sel of skipSelectors) {
      const btn = document.querySelector(sel);
      if (btn) {
        btn.click();
        reportBlocked("youtube-ad-skip");
      }
    }

    const player = document.querySelector(".html5-video-player");
    if (player && (player.classList.contains("ad-showing") || player.classList.contains("ad-interrupting"))) {
      const video = player.querySelector("video");
      if (video) {
        if (!video.muted) video.muted = true;
        if (Number.isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.1) {
          video.currentTime = video.duration;
          reportBlocked("youtube-ad-fastskip");
        } else {
          video.playbackRate = 16;
        }
      }
    }

    const enforcement = document.querySelector("ytd-enforcement-message-view-model");
    if (enforcement) {
      const dialog = enforcement.closest("tp-yt-paper-dialog");
      if (dialog) dialog.remove();
      const video = document.querySelector("video.html5-main-video");
      if (video && video.paused) {
        video.play().catch(() => {});
      }
      reportBlocked("youtube-anti-adblock");
    }
  }

  const startObserver = () => {
    const root = document.documentElement;
    if (!root) return;
    const obs = new MutationObserver(() => sweepAdPlayerAndPopups());
    obs.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ["class"] });
    setInterval(sweepAdPlayerAndPopups, 500);
  };

  if (document.documentElement) {
    startObserver();
  } else {
    document.addEventListener("DOMContentLoaded", startObserver, { once: true });
  }
})();
