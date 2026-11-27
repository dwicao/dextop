/* global DEXTOP_BLOCKED_DOMAINS, DEXTOP_URL_PATTERNS, DEXTOP_POPUNDER_DOMAINS */

const state = {
  enabled: true,
  cosmeticEnabled: true,
  allowlistedHosts: new Set(),
  customBlockedDomains: new Set()
};

const tabOriginHosts = new Map();
let nativePort = null;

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

function notifyBlocked(details, reqHost) {
  if (!nativePort) return;
  const pageHost =
    (details.tabId >= 0 ? tabOriginHosts.get(details.tabId) : "") ||
    extractHost(details.originUrl || details.documentUrl || "");
  try {
    nativePort.postMessage({
      type: "blocked",
      pageHost: pageHost || "",
      blockedHost: reqHost,
      resourceType: details.type || "other"
    });
  } catch (e) {
    // Ignore transient port errors during teardown
  }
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
    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

browser.runtime.onMessage.addListener((message, sender) => {
  if (!message || message.type !== "getCosmeticState") {
    return undefined;
  }
  const host = (message.host || extractHost(sender.url || "")).toLowerCase();
  const active = state.enabled && state.cosmeticEnabled && !isPageAllowlisted(host);
  return Promise.resolve({ active });
});

connectNativeBridge();
