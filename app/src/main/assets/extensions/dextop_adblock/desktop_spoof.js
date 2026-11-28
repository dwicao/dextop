(function () {
  // Desktop capability hardening in MAIN world before page scripts run.
  // Synchronously activates ONLY when GeckoSession is in USER_AGENT_MODE_DESKTOP
  // (Gecko emits a non-Android / non-Mobile navigator.userAgent).
  try {
    const origUa = (navigator && navigator.userAgent) || "";
    const isDesktopUa =
      origUa.length > 0 && !/Android|Mobile|iPhone|iPad|iPod/i.test(origUa);
    if (!isDesktopUa) {
      return;
    }

    const uaMatch = origUa.match(/Firefox\/(\d+(?:\.\d+)?)/i);
    const detectedVer = uaMatch ? uaMatch[1] : "";
    const ffVersion = detectedVer && parseFloat(detectedVer) >= 161 ? detectedVer : "161.0";
    const DESKTOP_UA =
      `Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:${ffVersion}) Gecko/20100101 Firefox/${ffVersion}`;
    const DESKTOP_PLATFORM = "Win32";
    const DESKTOP_OSCPU = "Windows NT 10.0; Win64; x64";
    const DESKTOP_APP_VERSION = "5.0 (Windows)";

    const navProto = Object.getPrototypeOf(navigator);
    const defineNavProp = (prop, getter) => {
      try {
        Object.defineProperty(navProto, prop, {
          configurable: true,
          enumerable: true,
          get: getter
        });
      } catch (e) {
        try {
          Object.defineProperty(navigator, prop, {
            configurable: true,
            enumerable: true,
            get: getter
          });
        } catch (ignored) {}
      }
    };

    defineNavProp("userAgent", () => DESKTOP_UA);
    defineNavProp("appVersion", () => DESKTOP_APP_VERSION);
    defineNavProp("platform", () => DESKTOP_PLATFORM);
    defineNavProp("oscpu", () => DESKTOP_OSCPU);
    defineNavProp("maxTouchPoints", () => 0);

    const brands = [
      { brand: "Chromium", version: "134" },
      { brand: "Not:A-Brand", version: "24" }
    ];
    const desktopUaData = {
      brands,
      mobile: false,
      platform: "Windows",
      getHighEntropyValues: async (hints) => {
        const result = {
          brands,
          mobile: false,
          platform: "Windows"
        };
        if (Array.isArray(hints)) {
          if (hints.includes("architecture")) result.architecture = "x86";
          if (hints.includes("bitness")) result.bitness = "64";
          if (hints.includes("model")) result.model = "";
          if (hints.includes("platformVersion")) result.platformVersion = "15.0.0";
          if (hints.includes("uaFullVersion")) result.uaFullVersion = ffVersion;
          if (hints.includes("fullVersionList")) result.fullVersionList = brands;
        }
        return result;
      },
      toJSON() {
        return { brands, mobile: false, platform: "Windows" };
      }
    };
    defineNavProp("userAgentData", () => desktopUaData);

    // Ensure screen metrics reflect landscape desktop dimensions
    const rawW = Number(window.screen && window.screen.width) || 0;
    const rawH = Number(window.screen && window.screen.height) || 0;
    if (rawW < 1280 || rawW < rawH) {
      const targetW = Math.max(rawW, 1920);
      const targetH = Math.max(rawH, 1080);
      const screenProto = Object.getPrototypeOf(window.screen);
      const defineScreenProp = (prop, val) => {
        try {
          Object.defineProperty(screenProto, prop, {
            configurable: true,
            enumerable: true,
            get: () => val
          });
        } catch (e) {}
      };
      defineScreenProp("width", targetW);
      defineScreenProp("availWidth", targetW);
      defineScreenProp("height", targetH);
      defineScreenProp("availHeight", targetH - 40);
    }

    // Spoof CSS/JS media queries that sniff touch-only mobile devices
    if (typeof window.matchMedia === "function") {
      const origMatchMedia = window.matchMedia.bind(window);
      const desktopTrueRe = /\(\s*(pointer|any-pointer)\s*:\s*fine\s*\)|\(\s*(hover|any-hover)\s*:\s*hover\s*\)/i;
      const desktopFalseRe = /\(\s*(pointer|any-pointer)\s*:\s*coarse\s*\)|\(\s*(hover|any-hover)\s*:\s*none\s*\)/i;

      window.matchMedia = function (query) {
        const mql = origMatchMedia(query);
        const q = String(query || "");
        let forcedMatch = null;
        if (desktopFalseRe.test(q)) {
          forcedMatch = false;
        } else if (desktopTrueRe.test(q)) {
          forcedMatch = true;
        }
        if (forcedMatch === null) {
          return mql;
        }
        return new Proxy(mql, {
          get(target, prop) {
            if (prop === "matches") return forcedMatch;
            const value = Reflect.get(target, prop, target);
            return typeof value === "function" ? value.bind(target) : value;
          }
        });
      };
    }

    // Lock responsive sites that set width=device-width without initial-scale (e.g. GitHub) to 1.0 scale
    // on top frame so wide nested elements never trigger recursive shrink-to-fit zoom-out.
    const lockResponsiveInitialScale = () => {
      try {
        if (window !== window.top || !document.head) return;
        const meta = document.querySelector('meta[name="viewport"]');
        if (!meta) return;
        const content = meta.getAttribute("content") || "";
        if (/width\s*=\s*device-width/i.test(content) && !/initial-scale\s*=/i.test(content)) {
          meta.setAttribute("content", `${content.replace(/,\s*$/, "")}, initial-scale=1.0`);
        }
      } catch (e) {}
    };

    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", lockResponsiveInitialScale, { once: true });
    } else {
      lockResponsiveInitialScale();
    }
    window.addEventListener("turbo:load", lockResponsiveInitialScale);
    window.addEventListener("popstate", lockResponsiveInitialScale);
  } catch (e) {
    // Non-fatal safeguard
  }
})();
