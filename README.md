# Dextop

A desktop-class Android web browser built on **Mozilla GeckoView** (`geckoview-omni`), tailored for **Samsung DeX** and Android desktop windowing, with **AdShield adblocking enabled by default**.

## Features

- **Mozilla GeckoView Engine**: Full Gecko rendering, isolated content processes, WebExtensions support, and hardware-accelerated compositing (`org.mozilla.geckoview:geckoview-omni:161.0.20261118180411`).
- **Default-On Adblocking (`AdShield`)**:
  - **Built-in WebExtension (`adblock@dextop.browser`)**: Blocks ad networks, tracking scripts, analytics beacons, cryptominers, and popunder redirects via `webRequest.onBeforeRequest`, plus cosmetic CSS hiding for empty ad containers.
  - **Native Gecko ContentBlocking**: Strict Enhanced Tracking Protection (`AntiTracking.STRICT`), Total Cookie Protection (`ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS`), query parameter stripping, Global Privacy Control (`GPC`), and Safe Browsing enabled out of the box.
  - **Per-Site Controls**: Tap the live blocked-counter shield pill in the omnibox to pause/resume protection for a site, inspect blocked domains, or add custom domain block rules.
- **Tailored for Samsung DeX**:
  - Automatic detection of Samsung DeX (`semDesktopModeEnabled`), `UI_MODE_TYPE_DESK`, external displays, wide freeform windows, and physical mouse/keyboard input.
  - Desktop User-Agent and Desktop Viewport enabled automatically in DeX mode (with quick per-tab Desktop/Mobile toggle and Auto/Desktop/Mobile preference).
  - Desktop horizontal Tab Strip (with middle-click to close tabs), collapsible Bookmarks Bar, multi-window support (`Ctrl+N`), Find-in-Page bar (`Ctrl+F`), page zoom (`Ctrl++`/`Ctrl+-`/`Ctrl+0`), and mouse right-click context menus.
  - Full hardware keyboard shortcut support (`Ctrl+T`, `Ctrl+W`, `Ctrl+Shift+T`, `Ctrl+Shift+N`, `Ctrl+L`, `Ctrl+R`, `Ctrl+1..9`, `Alt+Left/Right`, `F11`, `Esc`).

## Building

Requires JDK 17 and Android SDK (compileSdk 36 / minSdk 26):

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```
