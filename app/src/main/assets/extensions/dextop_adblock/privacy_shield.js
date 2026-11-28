(function () {
  // True Stealth Mode privacy bridge in MAIN world.
  // When stealthMode is true (default), DO NOT monkeypatch Navigator, Screen, Canvas, Audio, or WebGL
  // prototypes: GeckoView's C++ Baseline Fingerprinting Protection & Tracking Protection handle
  // anti-fingerprinting inside the native engine with zero JS tampering / VM contradiction signals.
  try {
    const origNavLang = (navigator && navigator.language) || "en-US";
    const origNavLangs = Array.isArray(navigator && navigator.languages)
      ? navigator.languages.slice()
      : [origNavLang];
    const origCores = Number(navigator && navigator.hardwareConcurrency) || 4;

    const state = {
      stealthMode: true,
      fpMode: "STANDARD",
      preventLangFp: true,
      reducedLang: normalizePrimaryLang(origNavLang),
      compatHooksInstalled: false
    };

    function normalizePrimaryLang(rawTag) {
      const clean = String(rawTag || "en-US")
        .split(",")[0]
        .split(";")[0]
        .trim()
        .replace("_", "-");
      if (!clean) return "en-US";
      const parts = clean.split("-").filter(Boolean);
      if (parts.length === 0) return "en-US";
      if (parts.length === 1) return parts[0].toLowerCase();
      return `${parts[0].toLowerCase()}-${parts[1].toUpperCase()}`;
    }

    function installCompatOverridesIfNeeded() {
      if (state.stealthMode || state.compatHooksInstalled) return;
      state.compatHooksInstalled = true;

      const navProto = Object.getPrototypeOf(navigator);
      const defineNavGetter = (prop, getter) => {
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

      defineNavGetter("language", () => {
        if (!state.preventLangFp) return origNavLang;
        return state.fpMode === "STRICT" ? "en-US" : state.reducedLang;
      });
      defineNavGetter("languages", () => {
        if (!state.preventLangFp) return Object.freeze(origNavLangs.slice());
        const tag = state.fpMode === "STRICT" ? "en-US" : state.reducedLang;
        return Object.freeze([tag]);
      });
      defineNavGetter("hardwareConcurrency", () => {
        if (state.fpMode === "OFF") return origCores;
        if (state.fpMode === "STRICT") return 2;
        return origCores >= 8 ? 8 : 4;
      });
    }

    window.addEventListener("dextop-privacy-state", (ev) => {
      try {
        const raw = ev && ev.detail;
        const parsed = typeof raw === "string" ? JSON.parse(raw) : raw;
        if (!parsed || typeof parsed !== "object") return;
        if (typeof parsed.stealthMode === "boolean") {
          state.stealthMode = parsed.stealthMode;
        }
        if (typeof parsed.fingerprintingMode === "string") {
          state.fpMode = parsed.fingerprintingMode;
        }
        if (typeof parsed.preventLanguageFingerprinting === "boolean") {
          state.preventLangFp = parsed.preventLanguageFingerprinting;
        }
        if (typeof parsed.reducedLanguageTag === "string" && parsed.reducedLanguageTag) {
          state.reducedLang = parsed.reducedLanguageTag;
        }
        if (!state.stealthMode) {
          installCompatOverridesIfNeeded();
        }
      } catch (e) {}
    });
  } catch (e) {
    // Non-fatal privacy shield guard
  }
})();
