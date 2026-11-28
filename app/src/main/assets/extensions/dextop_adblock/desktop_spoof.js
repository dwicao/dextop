(function () {
  // Desktop viewport stabilization in MAIN world without touching JS Navigator/Screen/matchMedia prototypes.
  // True Stealth Mode avoids JS API spoofing so anti-tamper & VM detectors see 100% native Gecko properties.
  try {
    const origUa = (navigator && navigator.userAgent) || "";
    const isDesktopUa =
      origUa.length > 0 && !/Android|Mobile|iPhone|iPad|iPod/i.test(origUa);
    if (!isDesktopUa) {
      return;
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
