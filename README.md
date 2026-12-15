# Dextop

A desktop-class Android web browser built on **Mozilla GeckoView** (`geckoview-omni`), tailored for **Samsung DeX** and Android desktop windowing, with **AdShield adblocking enabled by default**.

## Features

- **Mozilla GeckoView Engine**: Full Gecko rendering, isolated content processes, WebExtensions support, and hardware-accelerated compositing (`org.mozilla.geckoview:geckoview-omni:161.0.20261130185826`).
- **Default-On Adblocking (`AdShield`)**:
  - **Built-in WebExtension (`adblock@dextop.browser`)**: Blocks global & Indonesian regional ad/tracker/gambling/popunder networks (ABPindo-inspired filters + cosmetic CSS rules), YouTube JSON ad-pruning, and **SponsorBlock** auto-skip for sponsored YouTube segments (`sponsor`, `selfpromo`, `interaction`, `intro`, `outro`, `music_offtopic`) with progress-bar markers.
  - **Native Gecko ContentBlocking**: Strict Enhanced Tracking Protection (`AntiTracking.STRICT`), Total Cookie Protection (`ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS`), query parameter stripping, Global Privacy Control (`GPC`), and Safe Browsing enabled out of the box.
  - **Per-Site Controls**: Tap the live blocked-counter shield pill in the omnibox to pause/resume protection for a site, toggle Indonesian filters / SponsorBlock, inspect blocked domains, or add custom domain block rules.
- **100% Reliable Desktop Mode & Samsung DeX**:
  - Automatic detection of Samsung DeX (`semDesktopModeEnabled`), `UI_MODE_TYPE_DESK`, external displays, wide freeform windows, and physical mouse/keyboard input.
  - Multi-layer Desktop Mode enforcement: GeckoView Desktop UA & Viewport, HTTP `User-Agent` & `Sec-CH-UA-*` header spoofing (`webRequest.onBeforeSendHeaders`), synchronous `MAIN`-world JS hardening (`navigator.platform`, `maxTouchPoints`, `userAgentData`, `matchMedia` pointer/hover, `screen` metrics), and mobile host rewrites (`m.*` -> desktop).
  - Desktop horizontal Tab Strip (with middle-click to close tabs, hold-and-drag to reorder, and favicon-only pinned tabs in their own always-visible strip at the left), collapsible Bookmarks Bar, multi-window support (`Ctrl+N`), Find-in-Page bar (`Ctrl+F`), page zoom (`Ctrl++`/`Ctrl+-`/`Ctrl+0`), and mouse right-click context menus.
  - FOUC-free page loads (themed `coverUntilFirstPaint` + synchronous cosmetic injection before first visible paint) and a high-visibility text-selection highlight.
  - Full hardware keyboard shortcut support (`Ctrl+T`, `Ctrl+W`, `Ctrl+Shift+T`, `Ctrl+Shift+N`, `Ctrl+L`, `Ctrl+R`, `Ctrl+1..9`, `Alt+Left/Right`, `F11`, `Esc`).
- **Multi-Connection Pause/Resume Download Manager & In-App Updater**:
  - Multi-threaded HTTP `Range` chunk downloader (up to 4 concurrent connections with automatic fallback when servers don't support byte ranges) and persisted Pause/Resume state across sessions.
  - Built-in torrent downloading: `magnet:` links and `.torrent` files open a per-file picker and download the torrent's actual contents (pure-Kotlin engine: HTTP/UDP trackers, BEP9 magnet metadata, rarest-first pieces with SHA-1 verification, resume across restarts, foreground-service progress). Completed torrents land in `Downloads/Dextop` and auto-pause (optional seeding per torrent); torrents are refused while a proxy profile is active or in Private tabs.
  - Built-in In-App Updater backed by `version.json` & GitHub Releases (`Check for Updates` menu + periodic check, SHA-256 verification, and `FileProvider` APK install).
- **Gemini Web Agentic Coding & Dextop MCP Server (`:38901/mcp`)**:
  - Built-in **Gemini Web Agent (`gemini.google.com`)** floating Shadow-DOM HUD + multi-step tool loop (`<mcp_call>` -> MCP / Workspace execution -> `<mcp_result>` auto-reply), with `Ask Every`, `Auto-Run Safe Read`, or `Full Auto Loop` modes.
  - Connects out-of-the-box to built-in coding tools (`workspace_list_dir`, `workspace_read_file`, `workspace_edit_file`, `workspace_write_file`, `workspace_search_files`, `workspace_run_command`) + Dextop's local **MCP Server (`http://127.0.0.1:38901/mcp`, `browser_*` + `workspace_*`)** or any external HTTP MCP endpoint with Bearer authentication.

## Building

Requires JDK 21 and Android SDK (compileSdk 37 / minSdk 26):

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```
