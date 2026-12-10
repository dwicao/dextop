// Executed in MAIN world at document_start on YouTube domains.
// Implements Brave / uBlock Origin style JSON pruning, property traps, and ad-skip fallback.
(function () {
  if (window.__dextopYtAdShieldInstalled) return;
  window.__dextopYtAdShieldInstalled = true;

  let shieldActive = true;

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
      window.dispatchEvent(
        new CustomEvent(name, {
          detail: JSON.stringify(payload)
        })
      );
    } catch (e) {}
  }

  const sbState = {
    enabled: true,
    videoId: "",
    confirmedVideoId: "",
    lastFetchAt: 0,
    fetchAttempts: 0,
    segments: [],
    skippedUuids: new Set(),
    toastTimeout: null
  };

  window.addEventListener("dextop-adshield-state", (ev) => {
    const detail = parseEventDetail(ev);
    if (!detail) return;
    if (typeof detail.enabled === "boolean") {
      shieldActive = detail.enabled;
    }
    if (typeof detail.sponsorBlockEnabled === "boolean") {
      sbState.enabled = detail.sponsorBlockEnabled;
      if (!sbState.enabled) {
        sbState.segments = [];
        clearSponsorBarMarkers();
      }
    }
    if (shieldActive && sbState.enabled && sbState.videoId && sbState.confirmedVideoId !== sbState.videoId) {
      sbState.fetchAttempts = 0;
      requestSponsorBlockSegments(true);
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
    dispatchBridgeEvent("dextop-yt-ad-blocked", {
      host: label || "youtube-ad-scriptlet"
    });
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
    if (!shieldActive || document.hidden) return;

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

  // 5) SponsorBlock integration (auto-skip sponsor, selfpromo, interaction, intro, outro, music_offtopic)
  function getActivePlayerAndVideo() {
    const player =
      document.querySelector("#movie_player") ||
      document.querySelector(".html5-video-player");
    const video =
      (player && player.querySelector("video.html5-main-video")) ||
      (player && player.querySelector("video")) ||
      document.querySelector("video.html5-main-video") ||
      document.querySelector("video");
    return { player, video };
  }

  function requestSponsorBlockSegments(force) {
    if (!shieldActive || !sbState.enabled || !sbState.videoId) return;
    if (!force && sbState.confirmedVideoId === sbState.videoId) return;
    const now = Date.now();
    if (!force && sbState.fetchAttempts > 0 && now - sbState.lastFetchAt < 1200) return;
    if (!force && sbState.fetchAttempts >= 6) return;
    sbState.lastFetchAt = now;
    sbState.fetchAttempts += 1;
    dispatchBridgeEvent("dextop-sb-fetch", { videoId: sbState.videoId });
  }

  window.addEventListener("dextop-sb-segments", (ev) => {
    const detail = parseEventDetail(ev);
    if (!detail || !detail.videoId) return;
    const currentUrlVid = extractYoutubeVideoId(window.location.href);
    if (!sbState.videoId && currentUrlVid === detail.videoId) {
      sbState.videoId = currentUrlVid;
    }
    if (detail.videoId !== sbState.videoId) return;
    sbState.confirmedVideoId = detail.videoId;
    sbState.enabled = detail.enabled !== false;
    sbState.segments = Array.isArray(detail.segments) ? detail.segments : [];
    sbState.skippedUuids.clear();
    renderSponsorBarMarkers();
    sweepSponsorBlockPlayback();
  });

  function extractYoutubeVideoId(rawUrl) {
    try {
      const u = new URL(rawUrl || window.location.href);
      const v = u.searchParams.get("v");
      if (v && /^[a-zA-Z0-9_-]{11}$/.test(v)) return v;
      const m = u.pathname.match(/^\/(shorts|embed|live|v)\/([a-zA-Z0-9_-]{11})/);
      if (m) return m[2];
    } catch (e) {}
    return "";
  }

  function formatSbTime(sec) {
    const total = Math.max(0, Math.floor(sec));
    const m = Math.floor(total / 60);
    const s = total % 60;
    return `${m}:${s < 10 ? "0" : ""}${s}`;
  }

  function sbCategoryLabel(cat) {
    const map = {
      sponsor: "Sponsor",
      selfpromo: "Self-Promo",
      interaction: "Interaction Reminder",
      intro: "Intro",
      outro: "Outro / Credits",
      music_offtopic: "Non-Music Section",
      preview: "Preview / Recap",
      filler: "Filler"
    };
    return map[cat] || "Sponsor Segment";
  }

  function sbCategoryColor(cat) {
    const map = {
      sponsor: "#22c55e",
      selfpromo: "#eab308",
      interaction: "#ec4899",
      intro: "#06b6d4",
      outro: "#3b82f6",
      music_offtopic: "#f97316",
      preview: "#38bdf8",
      filler: "#a855f7"
    };
    return map[cat] || "#22c55e";
  }

  function showSponsorToast(text) {
    const player =
      document.querySelector("#movie_player") ||
      document.querySelector(".html5-video-player");
    const container = player || document.body || document.documentElement;
    if (!container) return;
    let pill = document.getElementById("dextop-sb-toast");
    if (!pill) {
      pill = document.createElement("div");
      pill.id = "dextop-sb-toast";
      pill.style.cssText = [
        player ? "position:absolute" : "position:fixed",
        "top:14px",
        "right:14px",
        "z-index:2147483647",
        "background:rgba(15,23,42,0.88)",
        "color:#f8fafc",
        "border:1px solid rgba(34,197,94,0.6)",
        "border-radius:999px",
        "padding:6px 12px",
        "font-size:12px",
        "font-family:system-ui,-apple-system,sans-serif",
        "font-weight:600",
        "pointer-events:none",
        "box-shadow:0 4px 12px rgba(0,0,0,0.35)",
        "transition:opacity 0.25s ease"
      ].join(";");
      container.appendChild(pill);
    } else if (pill.parentNode !== container) {
      pill.style.position = player ? "absolute" : "fixed";
      container.appendChild(pill);
    }
    pill.textContent = text;
    pill.style.opacity = "1";
    clearTimeout(sbState.toastTimeout);
    sbState.toastTimeout = setTimeout(() => {
      if (pill) pill.style.opacity = "0";
    }, 3200);
  }

  function clearSponsorBarMarkers() {
    document.querySelectorAll(".dextop-sb-marker").forEach((el) => el.remove());
  }

  function getProgressBarElement() {
    return (
      document.querySelector(".ytp-progress-bar") ||
      document.querySelector(".progress-bar-line")
    );
  }

  function renderSponsorBarMarkers() {
    clearSponsorBarMarkers();
    if (!shieldActive || !sbState.enabled || sbState.segments.length === 0) return;
    const bar = getProgressBarElement();
    const { video } = getActivePlayerAndVideo();
    if (!bar || !video || !Number.isFinite(video.duration) || video.duration <= 0) return;

    const dur = video.duration;
    for (const seg of sbState.segments) {
      if (!seg || !Array.isArray(seg.segment) || seg.segment.length < 2) continue;
      const start = Math.max(0, Number(seg.segment[0]) || 0);
      const end = Math.min(dur, Number(seg.segment[1]) || 0);
      if (end <= start) continue;
      const leftPct = (start / dur) * 100;
      const widthPct = Math.max(0.4, ((end - start) / dur) * 100);
      const marker = document.createElement("div");
      marker.className = "dextop-sb-marker";
      marker.title = `${sbCategoryLabel(seg.category)} (${formatSbTime(start)} - ${formatSbTime(end)})`;
      marker.style.cssText = [
        "position:absolute",
        "top:0",
        "bottom:0",
        `left:${leftPct.toFixed(3)}%`,
        `width:${widthPct.toFixed(3)}%`,
        `background:${sbCategoryColor(seg.category)}`,
        "opacity:0.85",
        "pointer-events:none",
        "z-index:45"
      ].join(";");
      bar.appendChild(marker);
    }
  }

  function checkSponsorBlockVideoChange() {
    const vid = extractYoutubeVideoId(window.location.href);
    if (!vid) {
      if (sbState.videoId) {
        sbState.videoId = "";
        sbState.confirmedVideoId = "";
        sbState.lastFetchAt = 0;
        sbState.fetchAttempts = 0;
        sbState.segments = [];
        sbState.skippedUuids.clear();
        clearSponsorBarMarkers();
      }
      return;
    }
    if (vid !== sbState.videoId) {
      sbState.videoId = vid;
      sbState.confirmedVideoId = "";
      sbState.lastFetchAt = 0;
      sbState.fetchAttempts = 0;
      sbState.segments = [];
      sbState.skippedUuids.clear();
      clearSponsorBarMarkers();
      requestSponsorBlockSegments(true);
    }
  }

  function sweepSponsorBlockPlayback() {
    if (document.hidden) return;
    checkSponsorBlockVideoChange();
    if (!shieldActive || !sbState.enabled || !sbState.videoId) return;

    if (sbState.confirmedVideoId !== sbState.videoId) {
      requestSponsorBlockSegments(false);
    }
    if (sbState.segments.length === 0) return;

    const { player, video } = getActivePlayerAndVideo();
    if (player && (player.classList.contains("ad-showing") || player.classList.contains("ad-interrupting"))) {
      return;
    }

    if (!video || !Number.isFinite(video.duration) || video.duration <= 0) return;

    if (!document.querySelector(".dextop-sb-marker") && getProgressBarElement()) {
      renderSponsorBarMarkers();
    }

    const now = video.currentTime;
    for (const seg of sbState.segments) {
      if (!seg || !Array.isArray(seg.segment) || seg.segment.length < 2) continue;
      if (seg.actionType && seg.actionType !== "skip") continue;
      const start = Number(seg.segment[0]) || 0;
      const end = Number(seg.segment[1]) || 0;
      if (end - start < 0.5) continue;
      const uuid = seg.UUID || `${start}-${end}`;
      if (now >= start && now < end - 0.35 && !sbState.skippedUuids.has(uuid)) {
        sbState.skippedUuids.add(uuid);
        const target = Math.min(end, Math.max(0, video.duration - 0.05));
        if (Math.abs(video.currentTime - target) > 0.25) {
          video.currentTime = target;
        }
        showSponsorToast(
          `AdShield • Skipped ${sbCategoryLabel(seg.category)} (${formatSbTime(start)} → ${formatSbTime(end)})`
        );
        reportBlocked(`sponsorblock:${seg.category || "sponsor"}`);
        break;
      }
    }
  }

  const startObserver = () => {
    const root = document.documentElement;
    if (!root) return;
    const obs = new MutationObserver(() => sweepAdPlayerAndPopups());
    obs.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ["class"] });
    window.addEventListener("yt-navigate-finish", checkSponsorBlockVideoChange);
    window.addEventListener("yt-page-data-updated", checkSponsorBlockVideoChange);
    window.addEventListener("popstate", checkSponsorBlockVideoChange);
    document.addEventListener("loadedmetadata", renderSponsorBarMarkers, true);
    // The MutationObserver above already drives ad sweeps on DOM/class changes;
    // a second 500 ms poll only duplicated its querySelector work.
    setInterval(sweepSponsorBlockPlayback, 250);
    checkSponsorBlockVideoChange();
  };

  if (document.documentElement) {
    startObserver();
  } else {
    document.addEventListener("DOMContentLoaded", startObserver, { once: true });
  }
})();
