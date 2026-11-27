/* global DEXTOP_BLOCKED_DOMAINS, DEXTOP_URL_PATTERNS, DEXTOP_POPUNDER_DOMAINS */

const state = {
  enabled: true,
  cosmeticEnabled: true,
  allowlistedHosts: new Set(),
  customBlockedDomains: new Set()
};

const tabOriginHosts = new Map();
let nativePort = null;

// Keys pruned by Brave / uBlock Origin json-prune rules in YouTube InnerTube payloads
const YT_AD_KEYS = new Set([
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

function extractHost(url) {
  try {
    return new URL(url).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

function matchesDomainSet(host, domainSet) {
  if (!host || domainSet.size === 0) return false;
  let candidate = host;
  while (candidate) {
    if (domainSet.has(candidate)) {
      return true;
    }
    const dotIndex = candidate.indexOf(".");
    if (dotIndex === -1) break;
    candidate = candidate.slice(dotIndex + 1);
  }
  return false;
}

function isPageAllowlisted(host) {
  return matchesDomainSet(host, state.allowlistedHosts);
}

function isYoutubeApiJsonUrl(url) {
  return /^https?:\/\/([^/]+\.)?youtube(-nocookie)?\.com\/(youtubei\/v1\/(player|next|browse|search|reel\/reel_watch_sequence)|get_video_info)/i.test(
    url
  );
}

function pruneYoutubeAdsInObject(node, depth = 0) {
  if (!node || typeof node !== "object" || depth > 24) return 0;
  let removed = 0;

  if (Array.isArray(node)) {
    for (let i = node.length - 1; i >= 0; i--) {
      const item = node[i];
      if (item && typeof item === "object") {
        let isAdItem = false;
        for (const key of YT_AD_KEYS) {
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
        removed += pruneYoutubeAdsInObject(item, depth + 1);
      }
    }
    return removed;
  }

  for (const key of Object.keys(node)) {
    if (YT_AD_KEYS.has(key)) {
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
      removed += pruneYoutubeAdsInObject(node[key], depth + 1);
    }
  }
  return removed;
}

function attachYoutubeJsonFilter(details) {
  if (typeof browser.webRequest.filterResponseData !== "function") return;
  try {
    const filter = browser.webRequest.filterResponseData(details.requestId);
    const decoder = new TextDecoder("utf-8");
    const encoder = new TextEncoder();
    const chunks = [];

    filter.ondata = (event) => {
      chunks.push(event.data);
    };

    filter.onstop = () => {
      try {
        let totalLen = 0;
        for (const c of chunks) totalLen += c.byteLength;
        const merged = new Uint8Array(totalLen);
        let offset = 0;
        for (const c of chunks) {
          merged.set(new Uint8Array(c), offset);
          offset += c.byteLength;
        }
        const text = decoder.decode(merged);
        const parsed = JSON.parse(text);
        const removed = pruneYoutubeAdsInObject(parsed);
        if (removed > 0) {
          notifyBlockedHost(
            tabOriginHosts.get(details.tabId) || extractHost(details.url),
            "youtube-ad-payload",
            "json-prune"
          );
          filter.write(encoder.encode(JSON.stringify(parsed)));
        } else {
          filter.write(merged);
        }
      } catch (e) {
        for (const c of chunks) {
          filter.write(c);
        }
      } finally {
        filter.close();
      }
    };

    filter.onerror = () => {
      try {
        filter.disconnect();
      } catch (e) {}
    };
  } catch (e) {
    // Fallback to MAIN-world scriptlet hooks
  }
}

function shouldBlockRequest(details) {
  if (!state.enabled) return false;

  const url = details.url || "";
  if (!url.startsWith("http://") && !url.startsWith("https://")) {
    return false;
  }

  const reqHost = extractHost(url);
  if (!reqHost) return false;

  if (details.type === "main_frame") {
    if (details.tabId >= 0) {
      tabOriginHosts.set(details.tabId, reqHost);
    }
    if (!isPageAllowlisted(reqHost) && matchesDomainSet(reqHost, DEXTOP_POPUNDER_DOMAINS)) {
      return true;
    }
    return false;
  }

  const originHost =
    (details.tabId >= 0 ? tabOriginHosts.get(details.tabId) : "") ||
    extractHost(details.originUrl || details.documentUrl || "");

  if (originHost && isPageAllowlisted(originHost)) {
    return false;
  }

  if (matchesDomainSet(reqHost, state.customBlockedDomains)) {
    return true;
  }

  if (matchesDomainSet(reqHost, DEXTOP_BLOCKED_DOMAINS)) {
    return true;
  }

  for (let i = 0; i < DEXTOP_URL_PATTERNS.length; i++) {
    if (DEXTOP_URL_PATTERNS[i].test(url)) {
      return true;
    }
  }

  return false;
}

function connectNativeBridge() {
  try {
    nativePort = browser.runtime.connectNative("dextopAdblock");
    nativePort.onMessage.addListener((msg) => {
      if (!msg || typeof msg !== "object") return;
      if (msg.type === "config") {
        if (typeof msg.enabled === "boolean") {
          state.enabled = msg.enabled;
        }
        if (typeof msg.cosmeticEnabled === "boolean") {
          state.cosmeticEnabled = msg.cosmeticEnabled;
        }
        if (Array.isArray(msg.allowlistedHosts)) {
          state.allowlistedHosts = new Set(
            msg.allowlistedHosts.map((h) => String(h).toLowerCase())
          );
        }
        if (Array.isArray(msg.customBlockedDomains)) {
          state.customBlockedDomains = new Set(
            msg.customBlockedDomains.map((h) => String(h).toLowerCase())
          );
        }
      }
    });
    nativePort.onDisconnect.addListener(() => {
      nativePort = null;
      setTimeout(connectNativeBridge, 1500);
    });
  } catch (e) {
    nativePort = null;
  }
}

function notifyBlockedHost(pageHost, blockedHost, resourceType) {
  if (!nativePort) return;
  try {
    nativePort.postMessage({
      type: "blocked",
      pageHost: pageHost || "",
      blockedHost: blockedHost || "tracker",
      resourceType: resourceType || "other"
    });
  } catch (e) {
    // Ignore transient port errors during teardown
  }
}

function notifyBlocked(details, reqHost) {
  const pageHost =
    (details.tabId >= 0 ? tabOriginHosts.get(details.tabId) : "") ||
    extractHost(details.originUrl || details.documentUrl || "");
  notifyBlockedHost(pageHost, reqHost, details.type);
}

browser.tabs.onUpdated.addListener((tabId, changeInfo) => {
  if (changeInfo.url) {
    const host = extractHost(changeInfo.url);
    if (host) {
      tabOriginHosts.set(tabId, host);
    }
  }
});

browser.tabs.onRemoved.addListener((tabId) => {
  tabOriginHosts.delete(tabId);
});

browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    if (shouldBlockRequest(details)) {
      notifyBlocked(details, extractHost(details.url));
      return { cancel: true };
    }

    if (
      state.enabled &&
      (details.type === "xmlhttprequest" || details.type === "other") &&
      isYoutubeApiJsonUrl(details.url || "")
    ) {
      const originHost =
        (details.tabId >= 0 ? tabOriginHosts.get(details.tabId) : "") ||
        extractHost(details.originUrl || details.documentUrl || details.url);
      if (!isPageAllowlisted(originHost)) {
        attachYoutubeJsonFilter(details);
      }
    }

    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

browser.runtime.onMessage.addListener((message, sender) => {
  if (!message || typeof message !== "object") return undefined;

  if (message.type === "getCosmeticState") {
    const host = (message.host || extractHost(sender.url || "")).toLowerCase();
    const active = state.enabled && state.cosmeticEnabled && !isPageAllowlisted(host);
    return Promise.resolve({ active, enabled: state.enabled && !isPageAllowlisted(host) });
  }

  if (message.type === "scriptletBlocked") {
    const host = extractHost(sender.url || "") || message.pageHost || "youtube.com";
    notifyBlockedHost(host, message.blockedHost || "youtube-ad-scriptlet", "scriptlet");
    return Promise.resolve({ ok: true });
  }

  return undefined;
});

connectNativeBridge();
