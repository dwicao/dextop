(function () {
  // Brave-style fingerprinting defense (canvas/audio/WebGL/hardware/language farbling) in MAIN world.
  try {
    const origNavLang = (navigator && navigator.language) || "en-US";
    const origNavLangs = Array.isArray(navigator && navigator.languages)
      ? navigator.languages.slice()
      : [origNavLang];

    const state = {
      fpMode: "STANDARD",
      preventLangFp: true,
      reducedLang: normalizePrimaryLang(origNavLang)
    };

    const reportedVectors = new Set();
    function reportFpBlocked(vector) {
      if (reportedVectors.has(vector)) return;
      reportedVectors.add(vector);
      try {
        window.dispatchEvent(
          new CustomEvent("dextop-fp-blocked", {
            detail: JSON.stringify({ vector })
          })
        );
      } catch (e) {}
    }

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

    window.addEventListener("dextop-privacy-state", (ev) => {
      try {
        const raw = ev && ev.detail;
        const parsed = typeof raw === "string" ? JSON.parse(raw) : raw;
        if (!parsed || typeof parsed !== "object") return;
        if (typeof parsed.fingerprintingMode === "string") {
          state.fpMode = parsed.fingerprintingMode;
        }
        if (typeof parsed.preventLanguageFingerprinting === "boolean") {
          state.preventLangFp = parsed.preventLanguageFingerprinting;
        }
        if (typeof parsed.reducedLanguageTag === "string" && parsed.reducedLanguageTag) {
          state.reducedLang = parsed.reducedLanguageTag;
        }
      } catch (e) {}
    });

    // Deterministic per-origin/per-tab session PRNG (Brave-style farbling seed)
    let sessionNonce = 0x9e3779b9;
    try {
      const buf = new Uint32Array(1);
      crypto.getRandomValues(buf);
      sessionNonce = buf[0] || sessionNonce;
    } catch (e) {}

    function originSeed() {
      const key = `${window.location && window.location.origin || "null"}|${sessionNonce}`;
      let h = 2166136261 >>> 0;
      for (let i = 0; i < key.length; i++) {
        h ^= key.charCodeAt(i);
        h = Math.imul(h, 16777619) >>> 0;
      }
      return h >>> 0;
    }

    function isFpActive() {
      return state.fpMode === "STANDARD" || state.fpMode === "STRICT";
    }

    function isStrictFp() {
      return state.fpMode === "STRICT";
    }

    // 1) Prevent fingerprinting via language settings (navigator.language / navigator.languages)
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
      return isStrictFp() ? "en-US" : state.reducedLang;
    });
    defineNavGetter("languages", () => {
      if (!state.preventLangFp) return Object.freeze(origNavLangs.slice());
      const tag = isStrictFp() ? "en-US" : state.reducedLang;
      return Object.freeze([tag]);
    });

    // 2) Hardware concurrency & deviceMemory bucketing (Brave standard/strict)
    const origCores = Number(navigator.hardwareConcurrency) || 4;
    const origMemory = navigator.deviceMemory;
    defineNavGetter("hardwareConcurrency", () => {
      if (!isFpActive()) return origCores;
      if (isStrictFp()) return 2;
      return origCores >= 8 ? 8 : 4;
    });
    if ("deviceMemory" in navigator) {
      defineNavGetter("deviceMemory", () => {
        if (!isFpActive()) return origMemory;
        return isStrictFp() ? 4 : 8;
      });
    }

    // 3) Canvas readback farbling (per-origin deterministic subtle LSB noise)
    function farbleCanvasPixelData(data) {
      if (!data || data.length < 16) return;
      const seed = originSeed();
      const step = Math.max(4 * 17, ((data.length / 64) | 0) & ~3);
      for (let i = 0; i < data.length - 3; i += step) {
        if (data[i + 3] === 0) continue;
        const delta = ((seed + i) & 1) === 0 ? 1 : -1;
        const channel = i + ((seed >> 2) % 3);
        const v = data[channel];
        data[channel] = v === 255 ? 254 : v === 0 ? 1 : v + delta;
      }
    }

    const origGetImageData =
      typeof CanvasRenderingContext2D !== "undefined" &&
      CanvasRenderingContext2D.prototype.getImageData;
    if (origGetImageData) {
      CanvasRenderingContext2D.prototype.getImageData = function (sx, sy, sw, sh, settings) {
        const img = origGetImageData.call(this, sx, sy, sw, sh, settings);
        if (isFpActive() && img && img.data && sw * sh >= 16) {
          try {
            farbleCanvasPixelData(img.data);
            reportFpBlocked("canvas-readback");
          } catch (e) {}
        }
        return img;
      };
    }

    const origToDataURL =
      typeof HTMLCanvasElement !== "undefined" && HTMLCanvasElement.prototype.toDataURL;
    if (origToDataURL && origGetImageData) {
      HTMLCanvasElement.prototype.toDataURL = function (...args) {
        if (isFpActive() && this.width * this.height >= 16) {
          try {
            const clone = document.createElement("canvas");
            clone.width = this.width;
            clone.height = this.height;
            const ctx = clone.getContext("2d");
            if (ctx) {
              ctx.drawImage(this, 0, 0);
              const img = origGetImageData.call(ctx, 0, 0, clone.width, clone.height);
              farbleCanvasPixelData(img.data);
              ctx.putImageData(img, 0, 0);
              reportFpBlocked("canvas-toDataURL");
              return origToDataURL.apply(clone, args);
            }
          } catch (e) {}
        }
        return origToDataURL.apply(this, args);
      };
    }

    // 4) AudioContext buffer farbling
    const origGetChannelData =
      typeof AudioBuffer !== "undefined" && AudioBuffer.prototype.getChannelData;
    if (origGetChannelData) {
      AudioBuffer.prototype.getChannelData = function (channel) {
        const arr = origGetChannelData.call(this, channel);
        if (isFpActive() && arr && arr.length > 0 && !arr.__dextopFarbled) {
          try {
            const seed = originSeed();
            const epsilon = ((seed & 0xff) / 255 - 0.5) * 1e-6;
            const stride = Math.max(1, (arr.length / 32) | 0);
            for (let i = 0; i < arr.length; i += stride) {
              arr[i] += epsilon;
            }
            Object.defineProperty(arr, "__dextopFarbled", { value: true });
            reportFpBlocked("audio-fingerprint");
          } catch (e) {}
        }
        return arr;
      };
    }

    // 5) WebGL vendor/renderer protection in STRICT mode
    function wrapWebGLGetParameter(proto) {
      if (!proto || !proto.getParameter) return;
      const origGetParameter = proto.getParameter;
      proto.getParameter = function (pname) {
        if (isStrictFp()) {
          if (pname === 0x9245) {
            reportFpBlocked("webgl-vendor");
            return "Mozilla";
          }
          if (pname === 0x9246) {
            reportFpBlocked("webgl-renderer");
            return "Mozilla";
          }
        }
        return origGetParameter.call(this, pname);
      };
    }
    if (typeof WebGLRenderingContext !== "undefined") {
      wrapWebGLGetParameter(WebGLRenderingContext.prototype);
    }
    if (typeof WebGL2RenderingContext !== "undefined") {
      wrapWebGLGetParameter(WebGL2RenderingContext.prototype);
    }
  } catch (e) {
    // Non-fatal privacy shield guard
  }
})();
