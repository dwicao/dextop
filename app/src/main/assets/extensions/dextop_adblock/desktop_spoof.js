(function () {
  // Desktop capability helper in MAIN world before page scripts run.
  // - In True Stealth Mode (native Gecko C++ X11/Linux desktop UA), JS prototypes stay untouched;
  //   only <meta name="viewport"> initial-scale stabilization runs.
  // - In Desktop Compatibility Mode (stealthMode=false, Windows UA set synchronously via GeckoSessionSettings),
  //   restores Win32/oscpu, maxTouchPoints=0, 1920x1080 screen, and fine-pointer matchMedia.
  try {
    const origUa = (navigator && navigator.userAgent) || "";
    const isDesktopUa =
      origUa.length > 0 && !/Android|Mobile|iPhone|iPad|iPod/i.test(origUa);
    if (!isDesktopUa) {
      return;
    }

    let compatApplied = false;
    function applyDesktopCompatibilitySpoofs() {
      if (compatApplied) return;
      compatApplied = true;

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

      defineNavProp("appVersion", () => DESKTOP_APP_VERSION);
      defineNavProp("platform", () => DESKTOP_PLATFORM);
      defineNavProp("oscpu", () => DESKTOP_OSCPU);
      defineNavProp("maxTouchPoints", () => 0);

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
    }

    // Synchronous detection via GeckoSessionSettings.userAgentOverride when Stealth Mode is off
    if (/Windows NT/i.test(origUa)) {
      applyDesktopCompatibilitySpoofs();
    } else {
      window.addEventListener("dextop-privacy-state", (ev) => {
        try {
          const raw = ev && ev.detail;
          const parsed = typeof raw === "string" ? JSON.parse(raw) : raw;
          if (parsed && parsed.stealthMode === false) {
            applyDesktopCompatibilitySpoofs();
          }
        } catch (e) {}
      });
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
