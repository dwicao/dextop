package com.dextop.browser.ui

import android.app.PictureInPictureParams
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.os.PersistableBundle
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.BuildConfig
import com.dextop.browser.DextopApp
import com.dextop.browser.R
import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.adblock.AdblockRuleMatcher
import com.dextop.browser.adblock.BuiltinFilterList
import com.dextop.browser.adblock.ColorSchemeOverride
import com.dextop.browser.adblock.FingerprintProfileEngine
import com.dextop.browser.adblock.FingerprintingMode
import com.dextop.browser.adblock.IdentityProfilePreset
import com.dextop.browser.adblock.ObliviousDnsPreset
import com.dextop.browser.adblock.ScreenProfilePreset
import com.dextop.browser.adblock.SecureDnsMode
import com.dextop.browser.adblock.SecureDnsProvider
import com.dextop.browser.adblock.WebRtcPolicy
import com.dextop.browser.agent.AgentAutoRunMode
import com.dextop.browser.crash.CrashActivity
import com.dextop.browser.crash.CrashLogger
import com.dextop.browser.crash.WebDebugLogger
import com.dextop.browser.data.DownloadHelper
import com.dextop.browser.data.DownloadRecord
import com.dextop.browser.data.DownloadStatus
import com.dextop.browser.data.SearchEngine
import com.dextop.browser.data.UrlResolver
import com.dextop.browser.update.EngineUpdateReport
import com.dextop.browser.update.GeckoEngineChannel
import com.dextop.browser.update.GeckoEngineUpdater
import com.dextop.browser.update.RemoteVersionInfo
import com.dextop.browser.update.UpdateChecker
import java.io.File
import com.dextop.browser.databinding.ActivityBrowserBinding
import com.dextop.browser.databinding.DialogGeminiAgentBinding
import com.dextop.browser.databinding.DialogAdshieldBinding
import com.dextop.browser.databinding.DialogEngineUpdaterBinding
import com.dextop.browser.databinding.DialogExtensionsBinding
import com.dextop.browser.databinding.DialogFilterListsBinding
import com.dextop.browser.databinding.DialogFingerprintSuiteBinding
import com.dextop.browser.databinding.DialogListPanelBinding
import com.dextop.browser.databinding.DialogMcpBinding
import com.dextop.browser.databinding.DialogNewTabPageBinding
import com.dextop.browser.databinding.DialogPrivacyStatsBinding
import com.dextop.browser.databinding.DialogSecureDnsBinding
import com.dextop.browser.databinding.DialogTabSearchBinding
import com.dextop.browser.databinding.DialogWebDebugBinding
import com.dextop.browser.databinding.IncludeShieldImpactStatsBinding
import com.dextop.browser.databinding.PopupOmniboxSuggestionsBinding
import com.dextop.browser.tabs.BulkCloseDirection
import com.dextop.browser.extensions.ExtensionManager
import com.dextop.browser.mcp.DextopMcpBridge
import com.dextop.browser.mcp.DextopMcpServer
import com.dextop.browser.mcp.DextopMcpService
import com.dextop.browser.dex.BrowserShortcut
import com.dextop.browser.dex.DesktopModePreference
import com.dextop.browser.dex.DexEnvironment
import com.dextop.browser.dex.DexState
import com.dextop.browser.dex.ShortcutDispatcher
import com.dextop.browser.tabs.BrowserTab
import com.dextop.browser.tabs.FaviconLoader
import com.dextop.browser.tabs.TabManager
import com.dextop.browser.tabs.TabSessionCallbacks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse
import kotlin.math.roundToInt

class BrowserActivity : AppCompatActivity(), TabSessionCallbacks, ExtensionManager.UiHost, DextopMcpBridge.Host {

    private lateinit var binding: ActivityBrowserBinding
    private lateinit var app: DextopApp
    private lateinit var tabManager: TabManager
    private lateinit var promptHelper: GeckoPromptHelper
    private lateinit var profileUiController: ProfileUiController
    private lateinit var tabStripAdapter: TabStripAdapter
    private lateinit var bookmarksBarAdapter: BookmarksBarAdapter

    private lateinit var dexState: DexState
    private var isFullscreen = false
    private var isInCaptionBarMode = false
    private var isInPipMode = false
    private var isImeVisible = false
    companion object {
        const val EXTRA_SKIP_SESSION_RESTORE = "dextop.extra.SKIP_SESSION_RESTORE"
    }

    private var currentZoomFactor = 1.0f
    private var activeExtensionPopupDialog: androidx.appcompat.app.AlertDialog? = null
    private var lastScrolledActiveTabId: String? = null
    private var lastObservedActiveTabId: String? = null
    private var isSyncingOmniboxText = false
    private var omniboxSuggestionsPopup: PopupWindow? = null
    private var omniboxSuggestionsAdapter: OmniboxSuggestionAdapter? = null
    private var omniboxDebounceJob: Job? = null
    private var findDebounceJob: Job? = null
    private var findGeneration = 0L
    private var isPrimaryTaskWindow = true
    private var attachedFaviconListener: ((String, String) -> Unit)? = null
    private var attachedOpenTabListener: ((String, Boolean) -> Unit)? = null

    private val requestBrowserRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val message = if (isDefaultBrowser()) {
                "Dextop is now your default browser"
            } else {
                "Dextop was not set as default browser"
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

    private val pickXpiLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            Toast.makeText(this, "Installing Firefox extension…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                runCatching {
                    app.extensionManager.installFromContentUri(uri) { result ->
                        handleExtensionInstallResult(result)
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        this@BrowserActivity,
                        "Unable to open .xpi file: ${err.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityBrowserBinding.inflate(layoutInflater)
        setContentView(binding.root)
        configureCaptionBarAppearance()
        setupWindowInsets()

        app = application as DextopApp
        isPrimaryTaskWindow = !intent.getBooleanExtra(EXTRA_SKIP_SESSION_RESTORE, false)
        app.extensionManager.setUiHost(this)
        app.mcpBridge.attachHost(this)
        attachedFaviconListener = { pageUrl, iconUrl ->
            runOnUiThread {
                if (!isDestroyed) tabManager.onFaviconDiscovered(pageUrl, iconUrl)
            }
        }
        attachedOpenTabListener = { url, select ->
            runOnUiThread {
                if (!isDestroyed) {
                    val active = tabManager.activeTab()
                    tabManager.openNewTab(
                        initialUrl = url,
                        isPrivate = active?.isPrivate ?: false,
                        desktopMode = active?.isDesktopMode ?: dexState.effectiveDesktopUserAgent,
                        select = select,
                        openAdjacent = true
                    )
                }
            }
        }
        app.adblockManager.setFaviconListener(attachedFaviconListener)
        app.adblockManager.setOpenTabListener(attachedOpenTabListener)
        promptHelper = GeckoPromptHelper(this, app.repository)
        dexState = DexEnvironment.inspect(
            context = this,
            config = resources.configuration,
            preference = app.repository.desktopModePreference,
            inDesktopWindow = isInCaptionBarMode
        )

        tabManager = TabManager(
            context = this,
            runtime = app.geckoRuntime,
            adblockManager = app.adblockManager,
            repository = app.repository,
            callbacks = this
        ).apply {
            persistSessionEnabled = isPrimaryTaskWindow
            activeContextId = app.profileManager.activeProfile.value.geckoContextId
        }
        profileUiController = ProfileUiController(
            activity = this,
            app = app,
            tabManager = tabManager,
            lifecycleScope = lifecycleScope,
            defaultDesktopModeProvider = { defaultDesktopMode() }
        )

        setupRecyclerViews()
        setupToolbarControls()
        setupFindBar()
        setupBackNavigation()
        observeState()

        val intentUrl = extractUrlFromIntent(intent)
        val skipRestore = !isPrimaryTaskWindow
        val restored = if (!skipRestore) tabManager.restoreSavedTabs() else false
        if (!restored) {
            tabManager.openNewTab(
                initialUrl = intentUrl ?: app.repository.homeUrl,
                isPrivate = false,
                desktopMode = dexState.effectiveDesktopUserAgent,
                select = true
            )
        } else if (intentUrl != null) {
            tabManager.openNewTab(
                initialUrl = intentUrl,
                isPrivate = false,
                desktopMode = dexState.effectiveDesktopUserAgent,
                select = true
            )
        }
        applyDexChromeLayout()
        maybeRunStartupUpdateCheck()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = extractUrlFromIntent(intent) ?: return
        tabManager.openNewTab(
            initialUrl = url,
            isPrivate = false,
            desktopMode = defaultDesktopMode(),
            select = true
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configureCaptionBarAppearance(newConfig)
        refreshDexEnvironment(newConfig)
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val active = tabManager.activeTab()
        if (!isInPipMode && (isFullscreen || active?.isMediaPlaying == true)) {
            enterPictureInPictureModeIfSupported(silent = true)
        }
    }

    @Suppress("DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        handlePipChanged(isInPictureInPictureMode)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        handlePipChanged(isInPictureInPictureMode)
    }

    private fun handlePipChanged(inPip: Boolean) {
        isInPipMode = inPip
        if (inPip && binding.findBarContainer.visibility == View.VISIBLE) {
            closeFindBar()
        }
        applyDexChromeLayout()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::tabManager.isInitialized) return
        when {
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                tabManager.hibernateBackgroundTabs(includeMediaTabs = false)
                FaviconLoader.clearMemoryCache()
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> {
                tabManager.hibernateBackgroundTabs(includeMediaTabs = false)
            }
        }
    }

    private fun configureCaptionBarAppearance(config: Configuration = resources.configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val isNight =
                (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val appearance = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                if (!isNight) WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS else 0
            val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
            window.insetsController?.setSystemBarsAppearance(appearance, mask)
        }
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { view, windowInsets ->
            if (isFullscreen) {
                isInCaptionBarMode = false
                binding.rootContainer.setPadding(0, 0, 0, 0)
                binding.chromeContainer.setPadding(0, 0, 0, 0)
                updateCaptionExclusionRects()
                return@setOnApplyWindowInsetsListener windowInsets
            }

            val captionInsets = windowInsets.getInsets(WindowInsetsCompat.Type.captionBar())
            val statusInsets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val bottomInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()
            )
            val imeVisibleNow = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0
            if (imeVisibleNow != isImeVisible) {
                isImeVisible = imeVisibleNow
                if (::dexState.isInitialized) {
                    view.post { applyDexChromeLayout() }
                }
            }

            binding.rootContainer.setPadding(0, 0, 0, bottomInsets.bottom)

            val canDrawIntoCaptionBar =
                captionInsets.top > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            val prevCaptionBarMode = isInCaptionBarMode

            if (canDrawIntoCaptionBar) {
                // Samsung DeX / Desktop Windowing caption bar: place tab strip inside the top caption bar
                // aligned alongside Minimize / Maximize / Close window controls.
                isInCaptionBarMode = true
                binding.chromeContainer.setPadding(0, 0, 0, 0)

                val viewWidth = view.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                val captionRects = windowInsets.getBoundingRects(WindowInsetsCompat.Type.captionBar())

                var leftReserve = cutoutInsets.left
                var rightReserve = cutoutInsets.right
                for (rect in captionRects) {
                    if (rect.isEmpty) continue
                    // Ignore malformed full-width/central caption rects that would squeeze the tab strip to 0 width
                    if (rect.width() >= (viewWidth * 0.65f).toInt()) continue
                    if (rect.left <= (viewWidth * 0.25f).toInt() && rect.right < viewWidth / 2) {
                        leftReserve = maxOf(leftReserve, rect.right)
                    } else if (rect.right >= (viewWidth * 0.75f).toInt() && rect.left > viewWidth / 2) {
                        rightReserve = maxOf(rightReserve, viewWidth - rect.left)
                    }
                }

                // Fallback margin on right if a DeX skin doesn't report caption button bounding rects
                if (captionRects.isEmpty() || rightReserve == 0) {
                    rightReserve = maxOf(rightReserve, dpToPx(136))
                }

                val stripParams = binding.tabStripRow.layoutParams
                val targetHeight = maxOf(captionInsets.top, dpToPx(38))
                if (stripParams.height != targetHeight) {
                    stripParams.height = targetHeight
                    binding.tabStripRow.layoutParams = stripParams
                }
                binding.tabStripRow.setPaddingRelative(
                    leftReserve + dpToPx(6),
                    0,
                    rightReserve + dpToPx(8),
                    0
                )
                binding.tabStripRow.post { updateCaptionExclusionRects() }
            } else {
                // Standard phone / pre-API 35 mode: sit cleanly below caption/status bars
                isInCaptionBarMode = false
                val topInset = maxOf(captionInsets.top, statusInsets.top, cutoutInsets.top)
                binding.chromeContainer.setPadding(0, topInset, 0, 0)
                val stripParams = binding.tabStripRow.layoutParams
                val defaultHeight = dpToPx(38)
                if (stripParams.height != defaultHeight) {
                    stripParams.height = defaultHeight
                    binding.tabStripRow.layoutParams = stripParams
                }
                binding.tabStripRow.setPaddingRelative(
                    cutoutInsets.left + dpToPx(6),
                    0,
                    cutoutInsets.right + dpToPx(8),
                    0
                )
                updateCaptionExclusionRects()
            }

            if (prevCaptionBarMode != isInCaptionBarMode &&
                ::dexState.isInitialized &&
                ::tabManager.isInitialized
            ) {
                view.post { refreshDexEnvironment() }
            }

            windowInsets
        }
    }

    private fun updateCaptionExclusionRects() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (!isInCaptionBarMode || isFullscreen) {
            ViewCompat.setSystemGestureExclusionRects(binding.tabStripRecycler, emptyList())
            listOf(
                binding.btnProfileSwitcher,
                binding.btnTabScrollLeft,
                binding.btnTabScrollRight,
                binding.btnSearchTabs,
                binding.btnNewTab,
                binding.btnNewPrivateTab,
                binding.btnNewWindow
            ).forEach { btn ->
                ViewCompat.setSystemGestureExclusionRects(btn, emptyList())
            }
            return
        }

        // Exclude interactive tabs and action buttons from Desktop Windowing / Samsung DeX caption drag
        // capture so clicks reach the browser tabs while empty header space remains draggable.
        val recycler = binding.tabStripRecycler
        val tabRects = buildList {
            for (i in 0 until recycler.childCount) {
                val child = recycler.getChildAt(i) ?: continue
                if (child.width > 0 && child.height > 0) {
                    add(Rect(child.left, child.top, child.right, child.bottom))
                }
            }
        }
        ViewCompat.setSystemGestureExclusionRects(recycler, tabRects)

        listOf(
            binding.btnProfileSwitcher,
            binding.btnTabScrollLeft,
            binding.btnTabScrollRight,
            binding.btnSearchTabs,
            binding.btnNewTab,
            binding.btnNewPrivateTab,
            binding.btnNewWindow
        ).forEach { btn ->
            val rects = if (btn.width > 0 && btn.height > 0) {
                listOf(Rect(0, 0, btn.width, btn.height))
            } else {
                emptyList()
            }
            ViewCompat.setSystemGestureExclusionRects(btn, rects)
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

    override fun onResume() {
        super.onResume()
        app.extensionManager.setUiHost(this)
        app.mcpBridge.attachHost(this)
        attachedFaviconListener?.let { app.adblockManager.setFaviconListener(it) }
        attachedOpenTabListener?.let { app.adblockManager.setOpenTabListener(it) }
        syncZoomBadgeFromRuntime()
    }

    override fun onPause() {
        tabManager.persistOpenTabsNow()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
    }

    override fun onDestroy() {
        omniboxDebounceJob?.cancel()
        findDebounceJob?.cancel()
        dismissOmniboxSuggestions()
        runCatching { activeExtensionPopupDialog?.dismiss() }
        activeExtensionPopupDialog = null
        tabManager.persistOpenTabsNow()
        app.mcpBridge.detachHost(this)
        app.extensionManager.detachUiHost(this)
        attachedFaviconListener?.let { app.adblockManager.removeFaviconListener(it) }
        attachedOpenTabListener?.let { app.adblockManager.removeOpenTabListener(it) }
        binding.geckoView.releaseSession()
        tabManager.closeAllSessions()
        super.onDestroy()
    }

    private fun extractUrlFromIntent(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_VIEW) {
            val raw = intent.dataString?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true)
            ) {
                return raw
            }
        }
        return null
    }

    private fun refreshDexEnvironment(config: Configuration = resources.configuration) {
        dexState = DexEnvironment.inspect(
            context = this,
            config = config,
            preference = app.repository.desktopModePreference,
            inDesktopWindow = isInCaptionBarMode
        )
        if (app.repository.desktopModePreference == DesktopModePreference.AUTO_DEX) {
            tabManager.syncDesktopModeForAutoDex(dexState.effectiveDesktopUserAgent)
        }
        tabManager.refreshViewportMode(config.screenWidthDp)
        applyDexChromeLayout()
    }

    private fun applyDexChromeLayout() {
        binding.dexModeBadge.text = when {
            dexState.isSamsungDex || dexState.isDeskUiMode -> getString(R.string.dex_badge_active)
            dexState.effectiveDesktopLayout -> getString(R.string.dex_badge_desktop)
            else -> getString(R.string.dex_badge_mobile)
        }

        val hideAllChrome = isFullscreen || isInPipMode
        binding.chromeContainer.visibility = if (hideAllChrome) View.GONE else View.VISIBLE

        val useMobileBottomBar = !hideAllChrome && !dexState.effectiveDesktopLayout && !isImeVisible
        binding.mobileBottomBar.visibility = if (useMobileBottomBar) View.VISIBLE else View.GONE

        // On compact phones, move secondary nav actions to mobileBottomBar so the omnibox stays wide.
        val topSecondaryVisibility = if (!dexState.effectiveDesktopLayout && !hideAllChrome) {
            View.GONE
        } else {
            View.VISIBLE
        }
        binding.btnBack.visibility = topSecondaryVisibility
        binding.btnForward.visibility = topSecondaryVisibility
        binding.btnHome.visibility = topSecondaryVisibility
        binding.btnExtensions.visibility = topSecondaryVisibility
        binding.btnDownloads.visibility = topSecondaryVisibility

        val showBookmarksBar =
            !hideAllChrome &&
                dexState.effectiveDesktopLayout &&
                app.repository.showBookmarksBar &&
                app.repository.bookmarks.value.isNotEmpty()
        binding.bookmarksBarRecycler.visibility = if (showBookmarksBar) View.VISIBLE else View.GONE
    }

    private fun setupRecyclerViews() {
        tabStripAdapter = TabStripAdapter(
            onSelectTab = { tabId -> tabManager.selectTab(tabId) },
            onCloseTab = { tabId -> closeTabWithUndo(tabId) },
            onTabContextMenu = { tabId, anchor ->
                showTabContextMenu(tabId, anchor)
            }
        )
        binding.tabStripRecycler.apply {
            layoutManager = LinearLayoutManager(this@BrowserActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = tabStripAdapter
            itemAnimator = null
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateCaptionExclusionRects()
                updateTabStripScrollButtons()
            }
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    updateCaptionExclusionRects()
                    updateTabStripScrollButtons()
                }
            })
            // Enable desktop mouse-wheel horizontal scrolling over the tab strip
            setOnGenericMotionListener { _, event ->
                if (event.action == android.view.MotionEvent.ACTION_SCROLL) {
                    val hDelta = event.getAxisValue(android.view.MotionEvent.AXIS_HSCROLL)
                    val vDelta = event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
                    val delta = if (hDelta != 0f) hDelta else -vDelta
                    if (delta != 0f) {
                        scrollBy((delta * dpToPx(72)).roundToInt(), 0)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
        }

        listOf(
            binding.btnTabScrollLeft,
            binding.btnTabScrollRight,
            binding.btnSearchTabs,
            binding.btnNewTab,
            binding.btnNewPrivateTab,
            binding.btnNewWindow
        ).forEach { btn ->
            btn.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateCaptionExclusionRects()
            }
        }

        bookmarksBarAdapter = BookmarksBarAdapter { bookmark ->
            tabManager.loadInActiveTab(bookmark.url)
        }
        binding.bookmarksBarRecycler.apply {
            layoutManager = LinearLayoutManager(this@BrowserActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = bookmarksBarAdapter
        }
    }

    private fun setupToolbarControls() {
        binding.btnProfileSwitcher.setOnClickListener {
            profileUiController.showProfilesManagerDialog()
        }
        binding.btnTabScrollLeft.setOnClickListener {
            binding.tabStripRecycler.smoothScrollBy(-dpToPx(220), 0)
        }
        binding.btnTabScrollRight.setOnClickListener {
            binding.tabStripRecycler.smoothScrollBy(dpToPx(220), 0)
        }
        binding.btnSearchTabs.setOnClickListener { showSearchTabsDialog() }

        binding.btnNewTab.setOnClickListener {
            tabManager.openNewTab(
                initialUrl = app.repository.homeUrl,
                isPrivate = false,
                desktopMode = dexState.effectiveDesktopUserAgent
            )
            focusOmnibox()
        }

        binding.btnNewPrivateTab.setOnClickListener {
            tabManager.openNewTab(
                initialUrl = app.repository.homeUrl,
                isPrivate = true,
                desktopMode = dexState.effectiveDesktopUserAgent
            )
            focusOmnibox()
        }

        binding.btnNewWindow.setOnClickListener { openNewDexWindow() }

        binding.btnBack.setOnClickListener {
            tabManager.activeTab()?.session?.goBack()
        }
        binding.btnForward.setOnClickListener {
            tabManager.activeTab()?.session?.goForward()
        }
        binding.btnReload.setOnClickListener {
            val tab = tabManager.activeTab() ?: return@setOnClickListener
            if (tab.isLoading) tab.session.stop() else tabManager.reloadActiveTab(bypassCache = false)
        }
        binding.btnHome.setOnClickListener {
            tabManager.loadInActiveTab(app.repository.homeUrl)
        }

        binding.btnMobileBack.setOnClickListener { tabManager.activeTab()?.session?.goBack() }
        binding.btnMobileForward.setOnClickListener { tabManager.activeTab()?.session?.goForward() }
        binding.btnMobileHome.setOnClickListener { tabManager.loadInActiveTab(app.repository.homeUrl) }
        binding.btnMobileTabs.setOnClickListener { showSearchTabsDialog() }
        binding.btnMobileShare.setOnClickListener { shareCurrentPage() }
        binding.btnMobileMenu.setOnClickListener { showOverflowMenu(it) }

        binding.btnCrashReload.setOnClickListener {
            tabManager.reloadActiveTab(bypassCache = false)
        }
        binding.btnCrashClose.setOnClickListener {
            tabManager.activeTab()?.id?.let { closeTabWithUndo(it) }
        }
        binding.btnCrashDiagnostics.setOnClickListener { openDiagnosticsViewer() }

        binding.btnBlankProfiles.setOnClickListener { profileUiController.showProfilesManagerDialog() }
        binding.btnBlankShieldSettings.setOnClickListener { showAdShieldDialog() }
        binding.btnBlankFullStats.setOnClickListener { showPrivacyStatsDialog() }

        setupOmniboxSuggestions()

        binding.ivSecurityIcon.setOnClickListener { showPageSecurityDialog() }

        binding.btnDesktopToggle.setOnClickListener {
            toggleDesktopModeFromUi()
        }

        binding.btnAdShield.setOnClickListener { showAdShieldDialog() }

        binding.btnBookmarkStar.setOnClickListener { toggleBookmarkForCurrentPage() }

        binding.btnZoomBadge.setOnClickListener { resetZoom() }

        binding.btnExtensions.setOnClickListener { showExtensionsDialog() }

        binding.btnDownloads.setOnClickListener { showDownloadsDialog() }

        binding.btnMenu.setOnClickListener { showOverflowMenu(it) }
    }

    private fun setupFindBar() {
        binding.etFindInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                findDebounceJob?.cancel()
                if (query.isEmpty()) {
                    performFind("", backwards = false)
                } else {
                    findDebounceJob = lifecycleScope.launch {
                        delay(150L)
                        performFind(query, backwards = false)
                    }
                }
            }
        })

        binding.etFindInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                findDebounceJob?.cancel()
                val backwards = event?.isShiftPressed == true
                performFind(binding.etFindInput.text?.toString().orEmpty(), backwards = backwards)
                true
            } else {
                false
            }
        }

        binding.btnFindNext.setOnClickListener {
            performFind(binding.etFindInput.text?.toString().orEmpty(), backwards = false)
        }
        binding.btnFindPrev.setOnClickListener {
            performFind(binding.etFindInput.text?.toString().orEmpty(), backwards = true)
        }
        binding.btnFindClose.setOnClickListener { closeFindBar() }
    }

    private fun performFind(query: String, backwards: Boolean) {
        val session = tabManager.activeTab()?.session ?: return
        val gen = ++findGeneration
        if (query.isEmpty()) {
            session.finder.clear()
            binding.tvFindCount.text = "0/0"
            return
        }
        val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else GeckoSession.FINDER_FIND_FORWARD
        session.finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        session.finder.find(query, flags).accept(
            { result ->
                if (gen != findGeneration || tabManager.activeTab()?.session !== session) return@accept
                if (result != null) {
                    binding.tvFindCount.text = "${result.current}/${result.total}"
                }
            },
            { err ->
                CrashLogger.logNonFatal(this, "SessionFinder", err)
            }
        )
    }

    private fun openFindBar() {
        binding.findBarContainer.visibility = View.VISIBLE
        binding.etFindInput.requestFocus()
        binding.etFindInput.selectAll()
        showKeyboard(binding.etFindInput)
    }

    private fun closeFindBar() {
        findDebounceJob?.cancel()
        ++findGeneration
        binding.findBarContainer.visibility = View.GONE
        binding.etFindInput.setText("")
        tabManager.activeTab()?.session?.finder?.clear()
        binding.geckoView.requestFocus()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    omniboxSuggestionsPopup?.isShowing == true || binding.etOmnibox.hasFocus() -> {
                        dismissOmniboxSuggestions()
                        blurOmnibox()
                    }
                    binding.findBarContainer.visibility == View.VISIBLE -> closeFindBar()
                    isFullscreen -> setFullscreen(false)
                    tabManager.activeTab()?.canGoBack == true -> tabManager.activeTab()?.session?.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.profileManager.activeProfile.collect { activeProfile ->
                        binding.viewProfileColorDot.backgroundTintList =
                            android.content.res.ColorStateList.valueOf(activeProfile.colorTag.colorHex)
                        val proxyBadge = activeProfile.proxy.compactBadgeLabel()
                        binding.tvActiveProfilePill.text = if (proxyBadge.isNotEmpty()) {
                            "${activeProfile.name} · $proxyBadge"
                        } else {
                            activeProfile.name
                        }
                        binding.btnProfileSwitcher.post { updateCaptionExclusionRects() }
                    }
                }
                launch {
                    app.repository.bookmarks.collect { bookmarks ->
                        bookmarksBarAdapter.submitList(bookmarks)
                    }
                }
                launch {
                    combine(
                        tabManager.tabs,
                        tabManager.activeTabId
                    ) { tabs, activeId ->
                        TabStripAdapter.fromTabs(tabs, activeId) to activeId
                    }.distinctUntilChanged().collect { (stripItems, activeId) ->
                        binding.btnMobileTabs.text = stripItems.size.toString()
                        tabStripAdapter.submitList(stripItems) {
                            binding.tabStripRecycler.post {
                                updateCaptionExclusionRects()
                                updateTabStripScrollButtons()
                                if (activeId != null && activeId != lastScrolledActiveTabId) {
                                    lastScrolledActiveTabId = activeId
                                    val activePos = stripItems.indexOfFirst { it.id == activeId }
                                    if (activePos in stripItems.indices) {
                                        binding.tabStripRecycler.smoothScrollToPosition(activePos)
                                    }
                                }
                            }
                        }
                        applyDexChromeLayout()
                    }
                }
                launch {
                    combine(
                        tabManager.tabs,
                        tabManager.activeTabId,
                        app.adblockManager.status,
                        app.adblockManager.filterListState
                    ) { tabs, activeId, adStatus, flState ->
                        Triple(tabs.firstOrNull { it.id == activeId }, adStatus, flState)
                    }.distinctUntilChanged().collect { (activeTab, adStatus, flState) ->
                        if (activeTab != null) {
                            if (activeTab.id != lastObservedActiveTabId) {
                                lastObservedActiveTabId = activeTab.id
                                if (binding.findBarContainer.visibility == View.VISIBLE) {
                                    findDebounceJob?.cancel()
                                    ++findGeneration
                                    binding.tvFindCount.text = "0/0"
                                }
                            }
                            renderActiveTab(activeTab, adStatus, flState)
                        }
                    }
                }
            }
        }
    }

    private fun renderActiveTab(
        tab: BrowserTab,
        adStatus: com.dextop.browser.adblock.AdblockStatus,
        filterListState: com.dextop.browser.adblock.FilterListSummaryState
    ) {
        val globalAdblockEnabled = adStatus.globalEnabled
        val allowlistedHosts = adStatus.allowlistedHosts
        if (binding.geckoView.session !== tab.session) {
            binding.geckoView.setSession(tab.session)
            app.extensionManager.onActiveTabSessionChanged()
        }
        tabManager.ensureActiveSessionNotified(tab.session)

        if (!binding.etOmnibox.hasFocus() && binding.etOmnibox.text?.toString() != tab.url) {
            isSyncingOmniboxText = true
            binding.etOmnibox.setText(tab.url)
            isSyncingOmniboxText = false
        }

        binding.btnBack.isEnabled = tab.canGoBack
        binding.btnBack.alpha = if (tab.canGoBack) 1.0f else 0.35f
        binding.btnForward.isEnabled = tab.canGoForward
        binding.btnForward.alpha = if (tab.canGoForward) 1.0f else 0.35f
        binding.btnMobileBack.isEnabled = tab.canGoBack
        binding.btnMobileBack.alpha = if (tab.canGoBack) 1.0f else 0.35f
        binding.btnMobileForward.isEnabled = tab.canGoForward
        binding.btnMobileForward.alpha = if (tab.canGoForward) 1.0f else 0.35f

        binding.tabCrashOverlay.visibility = if (tab.hasCrashed) View.VISIBLE else View.GONE

        val showBlankShieldDashboard = !tab.hasCrashed && UrlResolver.isBlankNewTabUrl(tab.url)
        binding.blankTabShieldOverlay.visibility = if (showBlankShieldDashboard) View.VISIBLE else View.GONE
        if (showBlankShieldDashboard) {
            bindShieldImpactSection(binding.blankShieldImpactSection, adStatus)
            val dnsText = when {
                adStatus.secureDnsMode == SecureDnsMode.OFF -> "OS DNS"
                adStatus.isOhttpDnsActive -> "OHTTP (${adStatus.obliviousDnsPreset.shortLabel})"
                else -> adStatus.secureDnsProvider.label
            }
            val rulesText = if (filterListState.totalRuleCount > 0) {
                "${filterListState.totalRuleCount} filter rules"
            } else {
                "${filterListState.enabledCount} lists"
            }
            binding.tvBlankShieldStatus.text =
                "${if (adStatus.globalEnabled) "Active" else "Paused"} · $rulesText · ${adStatus.fingerprintingMode.label} FP · $dnsText"
        }

        binding.btnReload.setImageResource(
            if (tab.isLoading) R.drawable.ic_close else R.drawable.ic_refresh
        )
        binding.progressBar.visibility = if (tab.isLoading) View.VISIBLE else View.GONE
        binding.progressBar.progress = tab.progress

        val isPlainHttp = tab.url.startsWith("http://", ignoreCase = true)
        binding.ivSecurityIcon.setImageResource(
            when {
                tab.isPrivate -> R.drawable.ic_incognito
                tab.isSecure -> R.drawable.ic_lock
                else -> R.drawable.ic_globe
            }
        )
        if (isPlainHttp) {
            binding.ivSecurityIcon.setColorFilter(
                ContextCompat.getColor(this, R.color.dextop_shield_paused)
            )
            binding.ivSecurityIcon.contentDescription = "Not secure (HTTP)"
        } else {
            binding.ivSecurityIcon.clearColorFilter()
            binding.ivSecurityIcon.contentDescription = when {
                tab.isPrivate -> "Private browsing"
                tab.isSecure -> "Connection is secure (HTTPS)"
                else -> "Site information"
            }
        }

        binding.btnDesktopToggle.setImageResource(
            if (tab.isDesktopMode) R.drawable.ic_desktop else R.drawable.ic_phone
        )

        val isProtected = AdblockRuleMatcher.isSiteProtected(
            tab.url,
            globalAdblockEnabled,
            allowlistedHosts
        )
        val stats = app.adblockManager.statsForUrl(tab.url)
        val totalOnPage = maxOf(stats.count, tab.nativeBlockedCount)
        binding.tvAdShieldCount.text = totalOnPage.toString()

        val shieldColor = ContextCompat.getColor(
            this,
            if (isProtected) R.color.dextop_shield_active else R.color.dextop_shield_paused
        )
        binding.tvAdShieldCount.setTextColor(shieldColor)
        binding.ivAdShieldIcon.setColorFilter(shieldColor)
        ViewCompat.setBackgroundTintList(
            binding.btnAdShield,
            ColorStateList.valueOf(
                ContextCompat.getColor(
                    this,
                    if (isProtected) R.color.dextop_shield_active_bg else R.color.dextop_shield_paused_bg
                )
            )
        )

        val isBookmarked = app.repository.isBookmarked(tab.url)
        binding.btnBookmarkStar.setImageResource(
            if (isBookmarked) R.drawable.ic_star_filled else R.drawable.ic_star
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val shortcut = ShortcutDispatcher.resolve(
                keyCode = event.keyCode,
                isCtrl = event.isCtrlPressed,
                isShift = event.isShiftPressed,
                isAlt = event.isAltPressed
            )
            if (shortcut != null && handleShortcut(shortcut)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleShortcut(shortcut: BrowserShortcut): Boolean {
        val active = tabManager.activeTab()
        when (shortcut) {
            BrowserShortcut.NEW_TAB -> {
                tabManager.openNewTab(
                    initialUrl = app.repository.homeUrl,
                    isPrivate = false,
                    desktopMode = defaultDesktopMode()
                )
                focusOmnibox()
            }
            BrowserShortcut.NEW_PRIVATE_TAB -> {
                tabManager.openNewTab(
                    initialUrl = app.repository.homeUrl,
                    isPrivate = true,
                    desktopMode = defaultDesktopMode()
                )
                focusOmnibox()
            }
            BrowserShortcut.REOPEN_CLOSED_TAB -> {
                tabManager.reopenLastClosedTab()
            }
            BrowserShortcut.CLOSE_TAB -> {
                if (active != null) {
                    closeTabWithUndo(active.id)
                }
            }
            BrowserShortcut.NEXT_TAB -> tabManager.selectNextTab()
            BrowserShortcut.PREV_TAB -> tabManager.selectPreviousTab()
            BrowserShortcut.FOCUS_OMNIBOX -> focusOmnibox()
            BrowserShortcut.RELOAD -> tabManager.reloadActiveTab(bypassCache = false)
            BrowserShortcut.HARD_RELOAD -> tabManager.reloadActiveTab(bypassCache = true)
            BrowserShortcut.FIND_IN_PAGE -> openFindBar()
            BrowserShortcut.BOOKMARK_PAGE -> toggleBookmarkForCurrentPage()
            BrowserShortcut.OPEN_HISTORY -> showHistoryDialog()
            BrowserShortcut.OPEN_DOWNLOADS -> showDownloadsDialog()
            BrowserShortcut.TOGGLE_BOOKMARKS_BAR -> {
                app.repository.showBookmarksBar = !app.repository.showBookmarksBar
                applyDexChromeLayout()
            }
            BrowserShortcut.BACK -> if (active?.canGoBack == true) active.session.goBack()
            BrowserShortcut.FORWARD -> if (active?.canGoForward == true) active.session.goForward()
            BrowserShortcut.ZOOM_IN -> adjustZoom(0.1f)
            BrowserShortcut.ZOOM_OUT -> adjustZoom(-0.1f)
            BrowserShortcut.ZOOM_RESET -> resetZoom()
            BrowserShortcut.TOGGLE_FULLSCREEN -> setFullscreen(!isFullscreen)
            BrowserShortcut.SEARCH_TABS -> showSearchTabsDialog()
            BrowserShortcut.NEW_WINDOW -> openNewDexWindow()
            BrowserShortcut.ESCAPE -> {
                when {
                    binding.findBarContainer.visibility == View.VISIBLE -> closeFindBar()
                    isFullscreen -> setFullscreen(false)
                    binding.etOmnibox.hasFocus() -> blurOmnibox()
                    active?.isLoading == true -> active.session.stop()
                    else -> return false
                }
            }
            BrowserShortcut.SWITCH_TAB_1 -> tabManager.selectTabByIndex(0)
            BrowserShortcut.SWITCH_TAB_2 -> tabManager.selectTabByIndex(1)
            BrowserShortcut.SWITCH_TAB_3 -> tabManager.selectTabByIndex(2)
            BrowserShortcut.SWITCH_TAB_4 -> tabManager.selectTabByIndex(3)
            BrowserShortcut.SWITCH_TAB_5 -> tabManager.selectTabByIndex(4)
            BrowserShortcut.SWITCH_TAB_6 -> tabManager.selectTabByIndex(5)
            BrowserShortcut.SWITCH_TAB_7 -> tabManager.selectTabByIndex(6)
            BrowserShortcut.SWITCH_TAB_8 -> tabManager.selectTabByIndex(7)
            BrowserShortcut.SWITCH_TAB_LAST -> {
                val last = tabManager.tabs.value.lastIndex
                if (last >= 0) tabManager.selectTabByIndex(last)
            }
        }
        return true
    }

    private fun focusOmnibox() {
        binding.etOmnibox.requestFocus()
        binding.etOmnibox.selectAll()
        showKeyboard(binding.etOmnibox)
        refreshOmniboxSuggestions("")
    }

    private fun blurOmnibox() {
        dismissOmniboxSuggestions()
        binding.etOmnibox.clearFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etOmnibox.windowToken, 0)
        tabManager.activeTab()?.let {
            isSyncingOmniboxText = true
            binding.etOmnibox.setText(it.url)
            isSyncingOmniboxText = false
        }
        binding.geckoView.requestFocus()
    }

    private fun setupOmniboxSuggestions() {
        val adapter = OmniboxSuggestionAdapter { suggestion ->
            tabManager.loadInActiveTab(suggestion.url)
            blurOmnibox()
        }
        omniboxSuggestionsAdapter = adapter

        binding.etOmnibox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (isSyncingOmniboxText || !binding.etOmnibox.hasFocus()) return
                val query = s?.toString().orEmpty()
                omniboxDebounceJob?.cancel()
                omniboxDebounceJob = lifecycleScope.launch {
                    delay(90L)
                    refreshOmniboxSuggestions(query)
                }
            }
        })

        binding.etOmnibox.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                refreshOmniboxSuggestions("")
            } else {
                dismissOmniboxSuggestions()
            }
        }

        binding.etOmnibox.setOnClickListener {
            if (binding.etOmnibox.hasFocus() && omniboxSuggestionsPopup?.isShowing != true) {
                refreshOmniboxSuggestions(binding.etOmnibox.text?.toString().orEmpty())
            }
        }

        binding.etOmnibox.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (omniboxSuggestionsPopup?.isShowing != true) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val chosen = omniboxSuggestionsAdapter?.moveSelection(1)
                    if (chosen != null) {
                        isSyncingOmniboxText = true
                        binding.etOmnibox.setText(chosen.url)
                        binding.etOmnibox.setSelection(chosen.url.length)
                        isSyncingOmniboxText = false
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val chosen = omniboxSuggestionsAdapter?.moveSelection(-1)
                    if (chosen != null) {
                        isSyncingOmniboxText = true
                        binding.etOmnibox.setText(chosen.url)
                        binding.etOmnibox.setSelection(chosen.url.length)
                        isSyncingOmniboxText = false
                    }
                    true
                }
                else -> false
            }
        }

        binding.etOmnibox.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                val highlighted = omniboxSuggestionsAdapter?.currentSelected()
                val target = highlighted?.url ?: binding.etOmnibox.text?.toString().orEmpty()
                tabManager.loadInActiveTab(target)
                blurOmnibox()
                true
            } else {
                false
            }
        }
    }

    private fun refreshOmniboxSuggestions(query: String) {
        if (!binding.etOmnibox.hasFocus()) return
        val openTabPairs = tabManager.tabs.value
            .filterNot { it.isPrivate || it.url.isBlank() }
            .map { it.title to it.url }
        val suggestions = UrlResolver.buildAddressSuggestions(
            rawQuery = query,
            history = app.repository.history.value,
            bookmarks = app.repository.bookmarks.value,
            openTabs = openTabPairs,
            maxResults = 8
        )
        if (suggestions.isEmpty()) {
            dismissOmniboxSuggestions()
            return
        }
        val adapter = omniboxSuggestionsAdapter ?: return
        adapter.submit(suggestions)

        val anchor = binding.omniboxContainer
        if (anchor.width <= 0) return

        val popup = omniboxSuggestionsPopup ?: run {
            val popupBinding = PopupOmniboxSuggestionsBinding.inflate(layoutInflater)
            popupBinding.rvOmniboxSuggestions.layoutManager = LinearLayoutManager(this)
            popupBinding.rvOmniboxSuggestions.adapter = adapter
            PopupWindow(
                popupBinding.root,
                maxOf(anchor.width, dpToPx(360)),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                false
            ).apply {
                isOutsideTouchable = true
                inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
                elevation = dpToPx(8).toFloat()
            }.also { omniboxSuggestionsPopup = it }
        }
        val popupWidth = maxOf(anchor.width, dpToPx(320))
        if (!popup.isShowing) {
            popup.width = popupWidth
            popup.showAsDropDown(anchor, 0, dpToPx(4))
        } else {
            popup.update(anchor, 0, dpToPx(4), popupWidth, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun dismissOmniboxSuggestions() {
        omniboxSuggestionsPopup?.let {
            if (it.isShowing) {
                runCatching { it.dismiss() }
            }
        }
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun adjustZoom(delta: Float) {
        currentZoomFactor = (currentZoomFactor + delta).coerceIn(0.5f, 2.0f)
        app.geckoRuntime.settings.fontSizeFactor = currentZoomFactor
        syncZoomBadgeFromRuntime()
    }

    private fun resetZoom() {
        currentZoomFactor = 1.0f
        app.geckoRuntime.settings.fontSizeFactor = 1.0f
        syncZoomBadgeFromRuntime()
    }

    private fun syncZoomBadgeFromRuntime() {
        currentZoomFactor = app.geckoRuntime.settings.fontSizeFactor.coerceIn(0.5f, 2.0f)
        val pct = (currentZoomFactor * 100f).roundToInt()
        binding.btnZoomBadge.text = "$pct%"
        binding.btnZoomBadge.visibility = if (pct == 100) View.GONE else View.VISIBLE
    }

    private fun showPageSecurityDialog() {
        val tab = tabManager.activeTab() ?: return
        val isInternal = tab.url.startsWith("about:", ignoreCase = true) ||
            tab.url.startsWith("moz-extension://", ignoreCase = true)
        val connectionLine = when {
            isInternal -> "Internal Browser Page"
            tab.isSecure -> "Connection is secure (HTTPS / TLS)"
            else -> "Not secure (Plain HTTP / Unencrypted)"
        }
        val normalizedHost = AdblockRuleMatcher.normalizeHost(tab.url)
        val host = tab.securityHost.ifBlank { normalizedHost ?: "—" }
        val status = app.adblockManager.status.value
        val adShieldLine = when {
            normalizedHost != null && normalizedHost in status.allowlistedHosts -> "Paused on this site"
            status.globalEnabled -> "Active"
            else -> "Globally off"
        }
        val rules = app.repository.listSitePermissionsForUrl(tab.url)
        val details = buildString {
            append(connectionLine)
            append("\n\nHost: ").append(host)
            if (tab.securityOrigin.isNotBlank()) {
                append("\nOrigin: ").append(tab.securityOrigin)
            }
            append("\nPrivate Mode: ").append(if (tab.isPrivate) "Yes (HTTPS-Only enforced)" else "No")
            append("\nAdShield: ").append(adShieldLine)
            if (rules.isNotEmpty()) {
                append("\nSaved Permissions: ").append(
                    rules.joinToString(", ") { "${it.permissionKey}=${if (it.allow) "Allow" else "Block"}" }
                )
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Page Security")
            .setMessage(details)
            .setNeutralButton("Clear Site Data") { _, _ ->
                if (normalizedHost != null) {
                    val flags = StorageController.ClearFlags.COOKIES or
                        StorageController.ClearFlags.DOM_STORAGES or
                        StorageController.ClearFlags.SITE_DATA or
                        StorageController.ClearFlags.NETWORK_CACHE or
                        StorageController.ClearFlags.IMAGE_CACHE
                    app.geckoRuntime.storageController.clearDataFromHost(normalizedHost, flags)
                    app.repository.clearSitePermissionsForHost(normalizedHost)
                    Toast.makeText(this, "Cleared cookies, cache & permissions for $normalizedHost", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "No active web host to clear", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("AdShield") { _, _ -> showAdShieldDialog() }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun closeTabWithUndo(tabId: String) {
        val closing = tabManager.tabs.value.firstOrNull { it.id == tabId }
        val closed = tabManager.closeTab(tabId, dexState.effectiveDesktopUserAgent)
        if (!closed || closing == null || closing.isPrivate || closing.url.isBlank()) return
        val label = closing.title.ifBlank { closing.url }.take(28)
        Snackbar.make(binding.rootContainer, "Closed \"$label\"", Snackbar.LENGTH_LONG)
            .setAction("UNDO") { tabManager.reopenLastClosedTab() }
            .show()
    }

    private fun shareCurrentPage() {
        val tab = tabManager.activeTab() ?: return
        val url = tab.url.trim()
        if (url.isBlank() || url.startsWith("about:")) {
            Toast.makeText(this, "Nothing to share on this tab", Toast.LENGTH_SHORT).show()
            return
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, tab.title.ifBlank { "Dextop" })
            putExtra(Intent.EXTRA_TEXT, url)
        }
        runCatching {
            startActivity(Intent.createChooser(shareIntent, "Share page via"))
        }.onFailure {
            Toast.makeText(this, "No share app available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enterPictureInPictureModeIfSupported(silent: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isFinishing || isDestroyed) {
            if (!silent) {
                Toast.makeText(this, "Picture-in-Picture requires Android 8.0+", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            if (!silent) {
                Toast.makeText(this, "Picture-in-Picture not supported on this device", Toast.LENGTH_SHORT).show()
            }
            return
        }
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }.onFailure {
            if (!silent) {
                Toast.makeText(this, "Unable to enter Picture-in-Picture", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveActivePageAsPdf() {
        val tab = tabManager.activeTab() ?: return
        if (!tab.session.isOpen || tab.url.isBlank()) {
            Toast.makeText(this, "Open a webpage before saving PDF", Toast.LENGTH_SHORT).show()
            return
        }
        val rawTitle = tab.title.ifBlank { UrlResolver.displayHost(tab.url) }.ifBlank { "page" }
        val safeBase = rawTitle.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').take(48).ifBlank { "page" }
        val filename = "${safeBase}_${System.currentTimeMillis() % 100_000}.pdf"
        val isPriv = tab.isPrivate
        val pageUrl = tab.url
        Toast.makeText(this, "Generating PDF…", Toast.LENGTH_SHORT).show()
        tab.session.saveAsPdf().accept(
            { inputStream ->
                if (inputStream == null) {
                    Toast.makeText(this, "Failed to generate PDF", Toast.LENGTH_SHORT).show()
                    return@accept
                }
                val appCtx = applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    val savedPath = runCatching {
                        inputStream.use { src ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val values = ContentValues().apply {
                                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                                    put(MediaStore.Downloads.IS_PENDING, 1)
                                }
                                val resolver = appCtx.contentResolver
                                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                    ?: throw java.io.IOException("Unable to create Downloads entry")
                                resolver.openOutputStream(uri)?.use { out ->
                                    src.copyTo(out)
                                } ?: throw java.io.IOException("Unable to write PDF stream")
                                values.clear()
                                values.put(MediaStore.Downloads.IS_PENDING, 0)
                                resolver.update(uri, values, null, null)
                                uri.toString()
                            } else {
                                @Suppress("DEPRECATION")
                                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                dir.mkdirs()
                                val outFile = File(dir, filename)
                                outFile.outputStream().use { out -> src.copyTo(out) }
                                outFile.absolutePath
                            }
                        }
                    }.getOrNull()
                    withContext(Dispatchers.Main) {
                        if (savedPath != null) {
                            app.repository.recordDownload(
                                DownloadRecord(
                                    id = System.currentTimeMillis(),
                                    filename = filename,
                                    url = pageUrl,
                                    mimeType = "application/pdf",
                                    status = DownloadStatus.COMPLETED,
                                    savedPathOrUri = savedPath,
                                    isPrivate = isPriv
                                )
                            )
                            Toast.makeText(appCtx, "Saved PDF: $filename", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(appCtx, "Failed to save PDF to Downloads", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            { err ->
                CrashLogger.logNonFatal(this, "SaveAsPdf", err)
                Toast.makeText(this, "Unable to save page as PDF", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showClearBrowsingDataDialog() {
        val labels = arrayOf(
            "Browsing History",
            "Cookies & Site Storage",
            "Cached Files & Images",
            "Saved Site Permissions"
        )
        val checked = booleanArrayOf(true, true, true, false)
        MaterialAlertDialogBuilder(this)
            .setTitle("Clear Browsing Data")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear Data") { _, _ ->
                if (checked[0]) {
                    app.repository.clearHistory()
                }
                var flags = 0L
                if (checked[1]) {
                    flags = flags or StorageController.ClearFlags.COOKIES or
                        StorageController.ClearFlags.DOM_STORAGES or
                        StorageController.ClearFlags.SITE_DATA or
                        StorageController.ClearFlags.AUTH_SESSIONS
                }
                if (checked[2]) {
                    flags = flags or StorageController.ClearFlags.NETWORK_CACHE or
                        StorageController.ClearFlags.IMAGE_CACHE
                }
                if (checked[3]) {
                    app.repository.clearAllSitePermissions()
                    flags = flags or StorageController.ClearFlags.PERMISSIONS
                }
                if (flags != 0L) {
                    app.geckoRuntime.storageController.clearData(flags)
                }
                Toast.makeText(this, "Selected browsing data cleared", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun setFullscreen(fullscreen: Boolean) {
        isFullscreen = fullscreen
        binding.chromeContainer.visibility = if (fullscreen) View.GONE else View.VISIBLE
        applyDexChromeLayout()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun openNewDexWindow() {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(EXTRA_SKIP_SESSION_RESTORE, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        startActivity(intent)
    }

    private fun toggleBookmarkForCurrentPage() {
        val tab = tabManager.activeTab() ?: return
        if (tab.url.isBlank() || tab.url.startsWith("about:")) return
        val added = app.repository.toggleBookmark(tab.title, tab.url)
        Toast.makeText(
            this,
            if (added) "Bookmark added" else "Bookmark removed",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.menu_browser, popup.menu)
        popup.menu.findItem(R.id.action_desktop_site)?.isChecked =
            tabManager.activeTab()?.isDesktopMode == true
        popup.menu.findItem(R.id.action_toggle_bookmarks_bar)?.isChecked =
            app.repository.showBookmarksBar
        popup.menu.findItem(R.id.action_default_browser)?.title =
            if (isDefaultBrowser()) "Default Browser (Active ✓)" else "Set as Default Browser"

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_profiles_manager -> {
                    profileUiController.showProfilesManagerDialog()
                    true
                }
                R.id.action_new_tab -> handleShortcut(BrowserShortcut.NEW_TAB)
                R.id.action_new_private_tab -> handleShortcut(BrowserShortcut.NEW_PRIVATE_TAB)
                R.id.action_new_window -> handleShortcut(BrowserShortcut.NEW_WINDOW)
                R.id.action_reopen_tab -> handleShortcut(BrowserShortcut.REOPEN_CLOSED_TAB)
                R.id.action_search_tabs -> {
                    showSearchTabsDialog()
                    true
                }
                R.id.action_desktop_site -> {
                    toggleDesktopModeFromUi()
                    true
                }
                R.id.action_find_in_page -> handleShortcut(BrowserShortcut.FIND_IN_PAGE)
                R.id.action_share_page -> {
                    shareCurrentPage()
                    true
                }
                R.id.action_save_pdf -> {
                    saveActivePageAsPdf()
                    true
                }
                R.id.action_pip -> {
                    enterPictureInPictureModeIfSupported(silent = false)
                    true
                }
                R.id.action_bookmarks -> {
                    showBookmarksDialog()
                    true
                }
                R.id.action_toggle_bookmarks_bar -> handleShortcut(BrowserShortcut.TOGGLE_BOOKMARKS_BAR)
                R.id.action_history -> handleShortcut(BrowserShortcut.OPEN_HISTORY)
                R.id.action_downloads -> handleShortcut(BrowserShortcut.OPEN_DOWNLOADS)
                R.id.action_hibernate_tabs -> {
                    val slept = tabManager.hibernateBackgroundTabs(includeMediaTabs = false)
                    Toast.makeText(
                        this,
                        if (slept > 0) "Put $slept inactive tab(s) to sleep" else "No active background tabs to sleep",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
                R.id.action_clear_data -> {
                    showClearBrowsingDataDialog()
                    true
                }
                R.id.action_extensions -> {
                    showExtensionsDialog()
                    true
                }
                R.id.action_mcp_server -> {
                    showMcpServerDialog()
                    true
                }
                R.id.action_gemini_agent -> {
                    showGeminiAgentDialog()
                    true
                }
                R.id.action_adshield -> {
                    showAdShieldDialog()
                    true
                }
                R.id.action_privacy_stats -> {
                    showPrivacyStatsDialog()
                    true
                }
                R.id.action_secure_dns -> {
                    showSecureDnsDialog()
                    true
                }
                R.id.action_dex_mode -> {
                    showDexModeDialog()
                    true
                }
                R.id.action_search_engine -> {
                    showSearchEngineDialog()
                    true
                }
                R.id.action_new_tab_page -> {
                    showNewTabPageDialog()
                    true
                }
                R.id.action_default_browser -> {
                    promptDefaultBrowser()
                    true
                }
                R.id.action_fullscreen -> handleShortcut(BrowserShortcut.TOGGLE_FULLSCREEN)
                R.id.action_shortcuts_help -> {
                    showShortcutsHelpDialog()
                    true
                }
                R.id.action_check_updates -> {
                    showEngineUpdaterDialog()
                    true
                }
                R.id.action_web_debug -> {
                    showWebDebugDialog()
                    true
                }
                R.id.action_crash_logs -> {
                    openDiagnosticsViewer()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showAdShieldDialog() {
        val tab = tabManager.activeTab()
        val currentUrl = tab?.url.orEmpty()
        val currentHost = AdblockRuleMatcher.normalizeHost(currentUrl)
        val status = app.adblockManager.status.value
        val stats = app.adblockManager.statsForUrl(currentUrl)

        val dialogBinding = DialogAdshieldBinding.inflate(layoutInflater)
        dialogBinding.tvAdShieldSummary.text =
            "Blocked ${maxOf(stats.count, tab?.nativeBlockedCount ?: 0)} on this page · ${status.totalBlockedSession} total"
        dialogBinding.tvAdShieldSiteSubtitle.text =
            currentHost?.let { "Site: $it" } ?: "Site: (no active domain)"

        dialogBinding.switchSiteProtection.isEnabled = currentHost != null
        dialogBinding.switchSiteProtection.isChecked = app.adblockManager.isProtectedForUrl(currentUrl)
        dialogBinding.switchGlobalAdblock.isChecked = status.globalEnabled
        dialogBinding.switchSponsorBlock.isChecked = status.sponsorBlockEnabled
        dialogBinding.switchPreventLangFp.isChecked = status.preventLanguageFingerprinting
        dialogBinding.switchStealthMode.isChecked = status.stealthModeEnabled
        dialogBinding.switchStrictEtp.isChecked = status.strictEtpEnabled

        fun refreshShieldActionLabels() {
            val latest = app.adblockManager.status.value
            val fpLabel = when (latest.fingerprintingMode) {
                FingerprintingMode.OFF -> "Off"
                FingerprintingMode.STANDARD -> "Zero-Tamper"
                FingerprintingMode.NATIVE_HARDENED -> "C++ RFP"
                FingerprintingMode.STRICT -> "Strict"
            }
            val dnsLabel = when (latest.secureDnsMode) {
                SecureDnsMode.OFF -> "Off"
                SecureDnsMode.AUTOMATIC -> if (latest.isOhttpDnsActive) {
                    "OHTTP (${latest.obliviousDnsPreset.shortLabel})"
                } else {
                    latest.secureDnsProvider.label
                }
                SecureDnsMode.STRICT -> if (latest.isOhttpDnsActive) {
                    "OHTTP (${latest.obliviousDnsPreset.shortLabel}, Strict)"
                } else {
                    "${latest.secureDnsProvider.label} (Strict)"
                }
            }
            dialogBinding.btnFingerprintingMode.text = "Fingerprinting: $fpLabel"
            dialogBinding.btnSecureDns.text = "Secure DNS: $dnsLabel"
            val flState = app.adblockManager.filterListState.value
            val flSummary = if (flState.isUpdating) {
                "Filter Lists: Updating..."
            } else if (flState.totalRuleCount > 0) {
                "Filter Lists: ${flState.enabledCount} active · ${flState.totalRuleCount} rules"
            } else {
                "Filter Lists: ${flState.enabledCount} enabled"
            }
            dialogBinding.btnFilterLists.text = flSummary
            dialogBinding.btnFingerprintSuite.text =
                "13-Vector Suite · ${latest.identityPreset.shortLabel}${if (latest.deterministicNoiseEnabled) " + Noise" else ""}"
        }
        refreshShieldActionLabels()

        dialogBinding.tvRecentBlockedList.text =
            if (stats.recentDomains.isEmpty()) "No ads or trackers blocked yet on this page."
            else stats.recentDomains.joinToString("\n") { "• $it" }

        var reloadNeeded = false

        dialogBinding.switchSiteProtection.setOnCheckedChangeListener { _, _ ->
            app.adblockManager.toggleSiteAllowlist(currentUrl)
            tabManager.refreshTrackingProtectionForUrl(currentUrl)
            reloadNeeded = true
        }

        dialogBinding.switchGlobalAdblock.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setGlobalEnabled(isChecked)
            tabManager.refreshTrackingProtectionForUrl(currentUrl)
            reloadNeeded = true
        }

        dialogBinding.switchSponsorBlock.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setSponsorBlockEnabled(isChecked)
            reloadNeeded = true
        }

        dialogBinding.switchPreventLangFp.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setPreventLanguageFingerprinting(isChecked)
            reloadNeeded = true
        }

        dialogBinding.switchStealthMode.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setStealthModeEnabled(isChecked)
            tabManager.refreshDesktopSettingsForAllTabs()
            reloadNeeded = true
        }

        dialogBinding.switchStrictEtp.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setStrictEtpEnabled(isChecked)
            reloadNeeded = true
        }

        dialogBinding.btnFingerprintingMode.setOnClickListener {
            showFingerprintingModeDialog {
                reloadNeeded = true
                refreshShieldActionLabels()
            }
        }

        dialogBinding.btnSecureDns.setOnClickListener {
            showSecureDnsDialog {
                refreshShieldActionLabels()
            }
        }

        val customRuleCount = app.adblockManager.status.value.customBlockedDomains.size
        val shieldDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Dextop AdShield")
            .setView(dialogBinding.root)
            .setNeutralButton("Custom Rules ($customRuleCount)", null)
            .setPositiveButton("Done", null)
            .setOnDismissListener {
                if (reloadNeeded) {
                    tab?.session?.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
                }
            }
            .create()

        dialogBinding.btnAddCustomDomain.setOnClickListener {
            val raw = dialogBinding.etCustomDomain.text?.toString().orEmpty()
            if (app.adblockManager.addCustomBlockedDomain(raw)) {
                dialogBinding.etCustomDomain.setText("")
                reloadNeeded = true
                shieldDialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.text =
                    "Custom Rules (${app.adblockManager.status.value.customBlockedDomains.size})"
                Toast.makeText(this, "Added block rule", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Enter a valid domain (e.g. ads.site.com)", Toast.LENGTH_SHORT).show()
            }
        }

        dialogBinding.btnFilterLists.setOnClickListener {
            showFilterListsDialog {
                reloadNeeded = true
                refreshShieldActionLabels()
            }
        }

        dialogBinding.btnFingerprintSuite.setOnClickListener {
            shieldDialog.dismiss()
            showFingerprintSuiteDialog()
        }

        dialogBinding.btnViewPrivacyStats.setOnClickListener {
            shieldDialog.dismiss()
            showPrivacyStatsDialog()
        }

        shieldDialog.show()
        shieldDialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            showCustomBlocklistDialog {
                reloadNeeded = true
                shieldDialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.text =
                    "Custom Rules (${app.adblockManager.status.value.customBlockedDomains.size})"
            }
        }
    }

    private fun showCustomBlocklistDialog(onChanged: () -> Unit) {
        val domains = app.adblockManager.status.value.customBlockedDomains.sorted()
        if (domains.isEmpty()) {
            Toast.makeText(this, "No custom blocked domains yet", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = BooleanArray(domains.size)
        MaterialAlertDialogBuilder(this)
            .setTitle("Custom Blocked Domains")
            .setMultiChoiceItems(domains.toTypedArray(), selected) { _, which, isChecked ->
                selected[which] = isChecked
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove Selected") { _, _ ->
                var removedAny = false
                domains.forEachIndexed { idx, domain ->
                    if (selected[idx] && app.adblockManager.removeCustomBlockedDomain(domain)) {
                        removedAny = true
                    }
                }
                if (removedAny) {
                    Toast.makeText(this, "Removed selected domain rules", Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }
            .show()
    }

    private fun showFilterListsDialog(onChanged: () -> Unit = {}) {
        val flBinding = DialogFilterListsBinding.inflate(layoutInflater)
        var changed = false

        fun renderFilterLists(flState: com.dextop.browser.adblock.FilterListSummaryState) {
            flBinding.tvFilterListsSummary.text = if (flState.isUpdating) {
                "Updating enabled filter lists..."
            } else {
                "${flState.enabledCount} active lists · ${flState.networkRuleCount} network + ${flState.cosmeticRuleCount} cosmetic rules"
            }
            flBinding.btnUpdateFilterLists.isEnabled = !flState.isUpdating
            flBinding.btnUpdateFilterLists.text = if (flState.isUpdating) "Updating..." else "Update Filter Lists Now"
            if (!flState.lastSyncError.isNullOrBlank()) {
                flBinding.tvFilterListsError.visibility = View.VISIBLE
                flBinding.tvFilterListsError.text = "Last sync note: ${flState.lastSyncError}"
            } else {
                flBinding.tvFilterListsError.visibility = View.GONE
            }

            flBinding.containerBuiltinLists.removeAllViews()
            flBinding.containerCustomLists.removeAllViews()

            val builtins = flState.items.filter { it.isBuiltin }
            for (item in builtins) {
                val builtinEnum = BuiltinFilterList.byId(item.id) ?: continue
                val sizeLabel = if (item.downloaded) {
                    " · ${AdblockRuleMatcher.formatDataSaved(item.byteSize)}"
                } else {
                    " · pending download"
                }
                val sw = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
                    text = "${item.label}$sizeLabel\n${item.description}"
                    isChecked = item.enabled
                    setOnCheckedChangeListener { _, isChecked ->
                        app.adblockManager.setBuiltinFilterListEnabled(builtinEnum, isChecked)
                        changed = true
                    }
                }
                flBinding.containerBuiltinLists.addView(sw)
            }

            val customs = flState.items.filter { !it.isBuiltin }
            if (customs.isEmpty()) {
                val emptyTv = android.widget.TextView(this).apply {
                    text = "No custom filter list URLs added yet."
                    textSize = 12f
                    setPadding(0, 6, 0, 6)
                    setTextColor(ContextCompat.getColor(context, R.color.dextop_text_secondary))
                }
                flBinding.containerCustomLists.addView(emptyTv)
            } else {
                for (item in customs) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                    }
                    val sizeLabel = if (item.downloaded) {
                        " (${AdblockRuleMatcher.formatDataSaved(item.byteSize)})"
                    } else {
                        " (pending)"
                    }
                    val sw = com.google.android.material.materialswitch.MaterialSwitch(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        text = "${item.label}$sizeLabel"
                        isChecked = item.enabled
                        setOnCheckedChangeListener { _, isChecked ->
                            app.adblockManager.setCustomFilterListEnabled(item.url, isChecked)
                            changed = true
                        }
                    }
                    val removeBtn = android.widget.Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                        text = "Remove"
                        textSize = 11.5f
                        setOnClickListener {
                            app.adblockManager.removeCustomFilterList(item.url)
                            changed = true
                        }
                    }
                    row.addView(sw)
                    row.addView(removeBtn)
                    flBinding.containerCustomLists.addView(row)
                }
            }
        }

        flBinding.btnUpdateFilterLists.setOnClickListener {
            app.adblockManager.refreshFilterListsNow(force = true)
            changed = true
        }

        flBinding.btnAddCustomFilterList.setOnClickListener {
            val rawUrl = flBinding.etCustomFilterListUrl.text?.toString().orEmpty().trim()
            if (app.adblockManager.addCustomFilterList(rawUrl)) {
                flBinding.etCustomFilterListUrl.setText("")
                changed = true
                Toast.makeText(this, "Added filter list & started download", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Enter a valid https:// filter list URL", Toast.LENGTH_SHORT).show()
            }
        }

        renderFilterLists(app.adblockManager.filterListState.value)
        val collectJob = lifecycleScope.launch {
            app.adblockManager.filterListState.collect { st ->
                renderFilterLists(st)
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Filter Lists (EasyList / ABP)")
            .setView(flBinding.root)
            .setPositiveButton("Done", null)
            .setOnDismissListener {
                collectJob.cancel()
                if (changed) onChanged()
            }
            .show()
    }

    private fun showFingerprintSuiteDialog() {
        val suiteBinding = DialogFingerprintSuiteBinding.inflate(layoutInflater)
        var reloadNeeded = false

        fun renderSuite() {
            val s = app.adblockManager.status.value
            val activeDesktop = tabManager.activeTab()?.isDesktopMode ?: true
            val shieldCfg = s.toShieldConfig(activeDesktop)
            val resolved = FingerprintProfileEngine.resolveDesktopIdentity(
                desktopMode = activeDesktop,
                stealthModeEnabled = s.stealthModeEnabled,
                requestedPreset = s.identityPreset,
                fingerprintingMode = s.fingerprintingMode
            )
            val effectiveLocale = FingerprintProfileEngine.resolveEffectiveLocaleTag(shieldCfg)
            val effectiveTz = if (s.fingerprintingMode == FingerprintingMode.STRICT) {
                "UTC (RFP)"
            } else {
                s.timezoneOverride.ifBlank { "System Default" }
            }

            suiteBinding.btnFpIdentityPreset.text = "Identity Profile: ${s.identityPreset.label}"
            suiteBinding.btnFpTierMode.text = "Protection Tier: ${s.fingerprintingMode.label}"
            suiteBinding.switchDeterministicNoise.isChecked = s.deterministicNoiseEnabled
            suiteBinding.tvProfileSeed.text = "Seed: ${s.profileSeed.take(12)}…"
            suiteBinding.btnFpScreenPreset.text = "Screen: ${s.screenPreset.label}"
            suiteBinding.btnFpColorScheme.text = "Theme: ${s.colorSchemeOverride.label}"
            suiteBinding.btnFpLocale.text =
                "Locale: ${s.localeOverride.ifBlank { "System ($effectiveLocale)" }}"
            suiteBinding.btnFpTimezone.text = "TZ: $effectiveTz"
            suiteBinding.btnFpWebRtcPolicy.text = "WebRTC: ${s.webRtcPolicy.label}"
            suiteBinding.switchSpoofWebGl.isChecked = s.spoofWebGlEnabled
            suiteBinding.switchSpoofDeviceSpecs.isChecked = s.spoofDeviceSpecsEnabled
            suiteBinding.switchBlockSensorsBattery.isChecked = s.blockSensorsAndBattery

            val noiseModeLabel = when {
                s.deterministicNoiseEnabled -> "Deterministic Seeded (${s.profileSeed.take(8)})"
                s.fingerprintingMode == FingerprintingMode.NATIVE_HARDENED -> "C++ Engine Randomization"
                s.fingerprintingMode == FingerprintingMode.STRICT -> "C++ Strict RFP"
                else -> "Zero-Tamper Genuine Native"
            }

            suiteBinding.tvFingerprintMatrix.text = buildString {
                val identityLabel = when {
                    resolved != null -> "${resolved.platform} · ${resolved.oscpu} (C++)"
                    activeDesktop -> "Native GeckoView Desktop"
                    else -> "Native Android Mobile"
                }
                val activeGpu = s.webglRendererOverride.ifBlank { resolved?.webglRenderer.orEmpty() }
                val activeCores = if (s.fingerprintingMode == FingerprintingMode.STRICT) 2 else (s.hardwareConcurrencyOverride.takeIf { it in 2..32 } ?: resolved?.hardwareConcurrency ?: 8)
                append("01 Identity: $identityLabel\n")
                append("02 Display: ${s.screenPreset.label} · 24-bit · ${s.colorSchemeOverride.label}\n")
                append("03 WebGL/GPU: ${if (s.spoofWebGlEnabled && resolved?.webglVendor != null && activeGpu.isNotBlank()) "${resolved.webglVendor} · $activeGpu" else "Native Hardware"}\n")
                append("04 Canvas: $noiseModeLabel\n")
                append("05 Audio DSP: $noiseModeLabel\n")
                append("06 Specs/Quota: ${if (s.spoofDeviceSpecsEnabled) "$activeCores cores · 10 GiB quota (C++)" else "Device native"}\n")
                append("07 Net/Media: Proxy=${s.activeProxy.displaySummary()} · WebRTC=${if (s.activeProxy.isEnabled) "PROXY_LOCKED" else s.webRtcPolicy.name}\n")
                append("08 Locale/TZ: $effectiveLocale · $effectiveTz\n")
                append("09 Headers/CH: Firefox UA · No Sec-CH-UA · Referer=origin\n")
                append("10 Text Metrics: ${if (s.deterministicNoiseEnabled) "Deterministic Seeded" else if (s.fingerprintingMode != FingerprintingMode.STANDARD && s.fingerprintingMode != FingerprintingMode.OFF) "C++ Font Visibility" else "Zero-Tamper Native"}\n")
                append("11 Client Rects: ${if (s.deterministicNoiseEnabled) "Deterministic Coherent" else "Zero-Tamper Native"}\n")
                append("12 CAPTCHA Trust: ${if (!s.deterministicNoiseEnabled && s.stealthModeEnabled) "Maximum (0 JS Hooks)" else "Noise/Compat Active"}\n")
                append("13 Audit Integrity: ${if (!s.deterministicNoiseEnabled && s.stealthModeEnabled) "Clean Native Prototypes" else "Stealth-Masked Prototypes"}")
            }
        }
        renderSuite()

        suiteBinding.btnFpIdentityPreset.setOnClickListener {
            val presets = IdentityProfilePreset.entries
            val current = app.adblockManager.status.value.identityPreset
            MaterialAlertDialogBuilder(this)
                .setTitle("Select OS / Browser Identity Profile")
                .setSingleChoiceItems(presets.map { it.label }.toTypedArray(), presets.indexOf(current).coerceAtLeast(0)) { dlg, which ->
                    app.adblockManager.setIdentityPreset(presets[which])
                    tabManager.refreshDesktopSettingsForAllTabs()
                    reloadNeeded = true
                    renderSuite()
                    dlg.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.btnFpTierMode.setOnClickListener {
            showFingerprintingModeDialog {
                reloadNeeded = true
                renderSuite()
            }
        }

        suiteBinding.switchDeterministicNoise.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setDeterministicNoiseEnabled(isChecked)
            reloadNeeded = true
            renderSuite()
        }

        suiteBinding.btnRegenerateSeed.setOnClickListener {
            val newSeed = app.adblockManager.regenerateProfileSeed()
            reloadNeeded = true
            renderSuite()
            Toast.makeText(this, "Generated new profile seed: ${newSeed.take(12)}…", Toast.LENGTH_SHORT).show()
        }

        suiteBinding.btnFpScreenPreset.setOnClickListener {
            val presets = ScreenProfilePreset.entries
            val current = app.adblockManager.status.value.screenPreset
            MaterialAlertDialogBuilder(this)
                .setTitle("Screen & Display Model (restart for native dimensions)")
                .setSingleChoiceItems(presets.map { it.label }.toTypedArray(), presets.indexOf(current).coerceAtLeast(0)) { dlg, which ->
                    app.adblockManager.setScreenPreset(presets[which])
                    reloadNeeded = true
                    renderSuite()
                    Toast.makeText(this, "Screen profile updated (restart app for native window size)", Toast.LENGTH_SHORT).show()
                    dlg.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.btnFpColorScheme.setOnClickListener {
            val schemes = ColorSchemeOverride.entries
            val current = app.adblockManager.status.value.colorSchemeOverride
            MaterialAlertDialogBuilder(this)
                .setTitle("Color Scheme Override")
                .setSingleChoiceItems(schemes.map { it.label }.toTypedArray(), schemes.indexOf(current).coerceAtLeast(0)) { dlg, which ->
                    app.adblockManager.setColorSchemeOverride(schemes[which])
                    reloadNeeded = true
                    renderSuite()
                    dlg.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.btnFpLocale.setOnClickListener {
            val locales = FingerprintProfileEngine.COMMON_LOCALES
            val current = app.adblockManager.status.value.localeOverride
            val idx = locales.indexOfFirst { it.first.equals(current, ignoreCase = true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Profile Locale & Accept-Language")
                .setSingleChoiceItems(locales.map { it.second }.toTypedArray(), idx) { dlg, which ->
                    app.adblockManager.setLocaleOverride(locales[which].first)
                    reloadNeeded = true
                    renderSuite()
                    dlg.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.btnFpTimezone.setOnClickListener {
            val zones = FingerprintProfileEngine.COMMON_TIMEZONES
            val current = app.adblockManager.status.value.timezoneOverride
            val idx = zones.indexOfFirst { it.first.equals(current, ignoreCase = true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Profile Timezone (applied at engine startup)")
                .setSingleChoiceItems(zones.map { it.second }.toTypedArray(), idx) { dlg, which ->
                    app.adblockManager.setTimezoneOverride(zones[which].first)
                    renderSuite()
                    Toast.makeText(this, "Timezone saved — restart Dextop to apply to all Gecko workers", Toast.LENGTH_LONG).show()
                    dlg.dismiss()
                }
                .setNeutralButton("Custom IANA") { dlg, _ ->
                    dlg.dismiss()
                    val input = EditText(this).apply {
                        hint = "e.g. Europe/Paris or Asia/Tokyo"
                        setText(current)
                        setSingleLine(true)
                    }
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Custom IANA Timezone")
                        .setView(input)
                        .setPositiveButton("Apply") { _, _ ->
                            val raw = input.text?.toString().orEmpty()
                            if (app.adblockManager.setTimezoneOverride(raw)) {
                                renderSuite()
                                Toast.makeText(this, "Timezone saved — restart Dextop to apply", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(this, "Invalid IANA timezone ID", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.btnFpWebRtcPolicy.setOnClickListener {
            val policies = WebRtcPolicy.entries
            val current = app.adblockManager.status.value.webRtcPolicy
            MaterialAlertDialogBuilder(this)
                .setTitle("WebRTC IP Leak Protection")
                .setSingleChoiceItems(policies.map { it.label }.toTypedArray(), policies.indexOf(current).coerceAtLeast(0)) { dlg, which ->
                    app.adblockManager.setWebRtcPolicy(policies[which])
                    reloadNeeded = true
                    renderSuite()
                    dlg.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        suiteBinding.switchSpoofWebGl.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setSpoofWebGlEnabled(isChecked)
            reloadNeeded = true
            renderSuite()
        }

        suiteBinding.switchSpoofDeviceSpecs.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setSpoofDeviceSpecsEnabled(isChecked)
            reloadNeeded = true
            renderSuite()
        }

        suiteBinding.switchBlockSensorsBattery.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setBlockSensorsAndBattery(isChecked)
            reloadNeeded = true
            renderSuite()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("13-Vector Fingerprint Suite")
            .setView(suiteBinding.root)
            .setPositiveButton("Done", null)
            .setOnDismissListener {
                if (reloadNeeded) {
                    tabManager.activeTab()?.session?.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
                }
            }
            .show()
    }

    private fun showFingerprintingModeDialog(onSelected: () -> Unit = {}) {
        val modes = FingerprintingMode.entries
        val current = app.adblockManager.status.value.fingerprintingMode
        val checkedIdx = modes.indexOf(current).coerceAtLeast(0)
        val labels = modes.map { it.label }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle("Block Fingerprinting (Brave-style)")
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val chosen = modes[which]
                app.adblockManager.setFingerprintingMode(chosen)
                tabManager.refreshDesktopSettingsForAllTabs()
                Toast.makeText(this, "Fingerprinting Shield: ${chosen.label}", Toast.LENGTH_SHORT).show()
                onSelected()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSecureDnsDialog(onUpdated: () -> Unit = {}) {
        val status = app.adblockManager.status.value
        val dnsBinding = DialogSecureDnsBinding.inflate(layoutInflater)

        when (status.secureDnsMode) {
            SecureDnsMode.AUTOMATIC -> dnsBinding.rbDohAuto.isChecked = true
            SecureDnsMode.STRICT -> dnsBinding.rbDohStrict.isChecked = true
            SecureDnsMode.OFF -> dnsBinding.rbDohOff.isChecked = true
        }
        when (status.secureDnsProvider) {
            SecureDnsProvider.CLOUDFLARE -> dnsBinding.rbProviderCloudflare.isChecked = true
            SecureDnsProvider.QUAD9 -> dnsBinding.rbProviderQuad9.isChecked = true
            SecureDnsProvider.ADGUARD -> dnsBinding.rbProviderAdGuard.isChecked = true
            SecureDnsProvider.NEXTDNS -> dnsBinding.rbProviderNextDns.isChecked = true
            SecureDnsProvider.GOOGLE -> dnsBinding.rbProviderGoogle.isChecked = true
            SecureDnsProvider.CUSTOM -> dnsBinding.rbProviderCustom.isChecked = true
        }
        dnsBinding.etCustomDohUri.setText(status.customDohUri)
        dnsBinding.switchObliviousHttp.isChecked = status.obliviousHttpDnsEnabled
        when (status.obliviousDnsPreset) {
            ObliviousDnsPreset.FASTLY_CLOUDFLARE -> dnsBinding.rbOhttpFastlyCloudflare.isChecked = true
            ObliviousDnsPreset.CUSTOM -> dnsBinding.rbOhttpCustom.isChecked = true
        }
        dnsBinding.etCustomOhttpRelayUri.setText(status.customOhttpRelayUri)
        dnsBinding.etCustomOhttpConfigUri.setText(status.customOhttpConfigUri)
        dnsBinding.etCustomOhttpTargetUri.setText(status.customOhttpTargetUri)

        fun updateProviderFieldState() {
            val dnsEnabled = dnsBinding.rgDohMode.checkedRadioButtonId != R.id.rbDohOff
            val ohttpEnabled = dnsEnabled && dnsBinding.switchObliviousHttp.isChecked
            dnsBinding.switchObliviousHttp.isEnabled = dnsEnabled
            dnsBinding.tvOhttpDescription.alpha = if (dnsEnabled) 1f else 0.5f

            val directDohEnabled = dnsEnabled && !ohttpEnabled
            for (i in 0 until dnsBinding.rgDohProvider.childCount) {
                dnsBinding.rgDohProvider.getChildAt(i).isEnabled = directDohEnabled
            }
            val isCustomDoh = dnsBinding.rgDohProvider.checkedRadioButtonId == R.id.rbProviderCustom
            dnsBinding.etCustomDohUri.isEnabled = directDohEnabled && isCustomDoh
            dnsBinding.etCustomDohUri.visibility = if (isCustomDoh && !ohttpEnabled) View.VISIBLE else View.GONE

            for (i in 0 until dnsBinding.rgOhttpPreset.childCount) {
                dnsBinding.rgOhttpPreset.getChildAt(i).isEnabled = ohttpEnabled
            }
            dnsBinding.rgOhttpPreset.visibility = if (dnsBinding.switchObliviousHttp.isChecked) View.VISIBLE else View.GONE
            val isCustomOhttp = dnsBinding.rbOhttpCustom.isChecked
            dnsBinding.layoutCustomOhttp.visibility =
                if (dnsBinding.switchObliviousHttp.isChecked && isCustomOhttp) View.VISIBLE else View.GONE
            dnsBinding.etCustomOhttpRelayUri.isEnabled = ohttpEnabled && isCustomOhttp
            dnsBinding.etCustomOhttpConfigUri.isEnabled = ohttpEnabled && isCustomOhttp
            dnsBinding.etCustomOhttpTargetUri.isEnabled = ohttpEnabled && isCustomOhttp
        }
        updateProviderFieldState()

        dnsBinding.rgDohMode.setOnCheckedChangeListener { _, _ -> updateProviderFieldState() }
        dnsBinding.rgDohProvider.setOnCheckedChangeListener { _, _ -> updateProviderFieldState() }
        dnsBinding.switchObliviousHttp.setOnCheckedChangeListener { _, _ -> updateProviderFieldState() }
        dnsBinding.rgOhttpPreset.setOnCheckedChangeListener { _, _ -> updateProviderFieldState() }

        MaterialAlertDialogBuilder(this)
            .setTitle("Use Secure DNS (DoH / Oblivious HTTP)")
            .setView(dnsBinding.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val mode = when (dnsBinding.rgDohMode.checkedRadioButtonId) {
                    R.id.rbDohStrict -> SecureDnsMode.STRICT
                    R.id.rbDohOff -> SecureDnsMode.OFF
                    else -> SecureDnsMode.AUTOMATIC
                }
                val provider = when (dnsBinding.rgDohProvider.checkedRadioButtonId) {
                    R.id.rbProviderQuad9 -> SecureDnsProvider.QUAD9
                    R.id.rbProviderAdGuard -> SecureDnsProvider.ADGUARD
                    R.id.rbProviderNextDns -> SecureDnsProvider.NEXTDNS
                    R.id.rbProviderGoogle -> SecureDnsProvider.GOOGLE
                    R.id.rbProviderCustom -> SecureDnsProvider.CUSTOM
                    else -> SecureDnsProvider.CLOUDFLARE
                }
                val customUri = dnsBinding.etCustomDohUri.text?.toString().orEmpty().trim()
                val ohttpEnabled = dnsBinding.switchObliviousHttp.isChecked
                val ohttpPreset = if (dnsBinding.rbOhttpCustom.isChecked) {
                    ObliviousDnsPreset.CUSTOM
                } else {
                    ObliviousDnsPreset.FASTLY_CLOUDFLARE
                }
                val customOhttpRelay = dnsBinding.etCustomOhttpRelayUri.text?.toString().orEmpty().trim()
                val customOhttpConfig = dnsBinding.etCustomOhttpConfigUri.text?.toString().orEmpty().trim()
                val customOhttpTarget = dnsBinding.etCustomOhttpTargetUri.text?.toString().orEmpty().trim()

                if (mode != SecureDnsMode.OFF && ohttpEnabled && ohttpPreset == ObliviousDnsPreset.CUSTOM) {
                    if (!AdblockManager.isValidHttpsEndpoint(customOhttpRelay) ||
                        !AdblockManager.isValidHttpsEndpoint(customOhttpConfig) ||
                        !AdblockManager.isValidHttpsEndpoint(customOhttpTarget)
                    ) {
                        Toast.makeText(
                            this,
                            "Enter valid https:// URLs for OHTTP Relay, Config, and Target",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setPositiveButton
                    }
                } else if (mode != SecureDnsMode.OFF &&
                    !ohttpEnabled &&
                    provider == SecureDnsProvider.CUSTOM &&
                    !AdblockManager.isValidHttpsEndpoint(customUri)
                ) {
                    Toast.makeText(this, "Enter a valid https:// DoH URL", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                app.adblockManager.setSecureDns(
                    mode = mode,
                    provider = provider,
                    customUri = customUri,
                    obliviousHttpEnabled = ohttpEnabled,
                    obliviousPreset = ohttpPreset,
                    customOhttpRelayUri = customOhttpRelay,
                    customOhttpConfigUri = customOhttpConfig,
                    customOhttpTargetUri = customOhttpTarget
                )
                onUpdated()
                val msg = when {
                    mode == SecureDnsMode.OFF -> "Secure DNS disabled (using system DNS)"
                    ohttpEnabled -> "Oblivious HTTP DNS active: ${ohttpPreset.label}"
                    else -> "Secure DNS active: ${provider.label}"
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun bindShieldImpactSection(
        section: IncludeShieldImpactStatsBinding,
        s: com.dextop.browser.adblock.AdblockStatus
    ) {
        section.tvStatTotalBlocked.text = s.lifetimeTotalBlocked.toString()
        section.tvStatDataSaved.text = AdblockRuleMatcher.formatDataSaved(s.lifetimeBytesSaved)
        section.tvStatTimeSaved.text = AdblockRuleMatcher.formatTimeSaved(s.lifetimeTimeSavedMs)
        section.tvStatBreakdown.text =
            "Ads blocked: ${s.lifetimeAdsBlocked} · Trackers blocked: ${s.lifetimeTrackersBlocked} · Fingerprinting attempts neutralized: ${s.lifetimeFingerprintingBlocked}"
        section.tvStatSessionSummary.text =
            "Current session: ${s.totalBlockedSession} blocked (${AdblockRuleMatcher.formatDataSaved(s.sessionBytesSaved)}, ${AdblockRuleMatcher.formatTimeSaved(s.sessionTimeSavedMs)})"
    }

    private fun showPrivacyStatsDialog() {
        val statsBinding = DialogPrivacyStatsBinding.inflate(layoutInflater)
        lateinit var dialog: androidx.appcompat.app.AlertDialog

        fun renderStats() {
            val s = app.adblockManager.status.value
            bindShieldImpactSection(statsBinding.shieldImpactSection, s)

            val dnsSummary = when {
                s.secureDnsMode == SecureDnsMode.OFF -> "Off (System DNS)"
                s.isOhttpDnsActive -> "${s.secureDnsMode.label} — Oblivious HTTP (${s.obliviousDnsPreset.label})"
                else -> "${s.secureDnsMode.label} — ${s.secureDnsProvider.label}"
            }
            statsBinding.tvStatProtectionsSummary.text = buildString {
                append("• AdShield Blocker: ${if (s.globalEnabled) "Active" else "Paused"}\n")
                append("• Identity Profile: ${s.identityPreset.label}\n")
                append("• True Stealth Mode: ${if (s.stealthModeEnabled) "Active (native C++ shield, zero JS tampering)" else "Off (JS compatibility overrides)"}\n")
                append("• Block Fingerprinting: ${s.fingerprintingMode.label}\n")
                append("• Deterministic Noise: ${if (s.deterministicNoiseEnabled) "Active (Seed ${s.profileSeed.take(8)}…)" else "Off"}\n")
                append("• WebRTC IP Policy: ${s.webRtcPolicy.label}\n")
                append("• Locale / Timezone: ${s.localeOverride.ifBlank { "System" }} / ${s.timezoneOverride.ifBlank { "System" }}\n")
                append("• Language Privacy: ${if (s.preventLanguageFingerprinting) "Active (synced HTTP Accept-Language)" else "Off"}\n")
                append("• YouTube Shorts Filter: ${if (s.blockYoutubeShortsEnabled) "Active" else "Off"}\n")
                append("• Secure DNS (DoH): $dnsSummary")
            }

            statsBinding.tvStatTopDomains.text = if (s.topBlockedDomains.isEmpty()) {
                "Browse websites with AdShield active to collect blocked domain statistics."
            } else {
                s.topBlockedDomains.entries
                    .sortedByDescending { it.value }
                    .take(15)
                    .joinToString("\n") { (domain, hits) -> "• $domain  ($hits)" }
            }
        }

        renderStats()

        val observerJob = lifecycleScope.launch {
            app.adblockManager.status.collect {
                renderStats()
            }
        }

        statsBinding.btnStatConfigureShields.setOnClickListener {
            dialog.dismiss()
            showAdShieldDialog()
        }
        statsBinding.btnStatReset.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Reset Privacy Statistics?")
                .setMessage("Clear lifetime blocked ads, trackers, data saved, and time saved counters?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ ->
                    app.adblockManager.resetPrivacyStats()
                    Toast.makeText(this, "Privacy stats reset", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Privacy & Shield Stats")
            .setView(statsBinding.root)
            .setPositiveButton("Close", null)
            .setOnDismissListener { observerJob.cancel() }
            .show()
    }

    private fun showBookmarksDialog() {
        val panelBinding = DialogListPanelBinding.inflate(layoutInflater)
        panelBinding.etPanelSearch.visibility = View.VISIBLE
        panelBinding.etPanelSearch.hint = "Filter bookmarks by title or URL…"
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        var query = ""

        fun filteredRows(): List<PanelRow> {
            val all = app.repository.bookmarks.value
            val matching = if (query.isBlank()) {
                all
            } else {
                all.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.url.contains(query, ignoreCase = true)
                }
            }
            return matching.map { PanelRow(it.id, it.title, it.url, it.url, deletable = true) }
        }

        lateinit var adapter: SimplePanelAdapter
        fun refreshList() {
            val rows = filteredRows()
            adapter.updateRows(rows)
            panelBinding.tvEmptyList.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        }

        adapter = SimplePanelAdapter(
            rows = filteredRows(),
            onClick = { row ->
                dialog.dismiss()
                tabManager.loadInActiveTab(row.payloadUrl)
            },
            onDelete = { row ->
                app.repository.removeBookmark(row.id)
                refreshList()
            }
        )
        panelBinding.panelRecyclerView.layoutManager = LinearLayoutManager(this)
        panelBinding.panelRecyclerView.adapter = adapter
        panelBinding.tvEmptyList.visibility =
            if (app.repository.bookmarks.value.isEmpty()) View.VISIBLE else View.GONE

        panelBinding.etPanelSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                refreshList()
            }
        })

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Bookmarks")
            .setView(panelBinding.root)
            .setNeutralButton("Export HTML") { _, _ ->
                val html = app.repository.exportBookmarksAsNetscapeHtml()
                val exportIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/html"
                    putExtra(Intent.EXTRA_SUBJECT, "Dextop Bookmarks Export")
                    putExtra(Intent.EXTRA_TEXT, html)
                }
                runCatching {
                    startActivity(Intent.createChooser(exportIntent, "Export Bookmarks HTML"))
                }.onFailure {
                    copyToClipboard("Bookmarks HTML", html)
                }
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showHistoryDialog() {
        val panelBinding = DialogListPanelBinding.inflate(layoutInflater)
        panelBinding.etPanelSearch.visibility = View.VISIBLE
        panelBinding.etPanelSearch.hint = "Filter history by title or URL…"
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        var query = ""

        fun filteredRows(): List<PanelRow> {
            val all = app.repository.history.value
            val matching = if (query.isBlank()) {
                all
            } else {
                all.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.url.contains(query, ignoreCase = true)
                }
            }
            return matching.map { PanelRow(it.url, it.title, it.url, it.url) }
        }

        val adapter = SimplePanelAdapter(
            rows = filteredRows(),
            onClick = { row ->
                dialog.dismiss()
                tabManager.loadInActiveTab(row.payloadUrl)
            }
        )
        panelBinding.panelRecyclerView.layoutManager = LinearLayoutManager(this)
        panelBinding.panelRecyclerView.adapter = adapter
        panelBinding.tvEmptyList.visibility =
            if (app.repository.history.value.isEmpty()) View.VISIBLE else View.GONE

        panelBinding.etPanelSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                val rows = filteredRows()
                adapter.updateRows(rows)
                panelBinding.tvEmptyList.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
            }
        })

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("History (Ctrl+H)")
            .setView(panelBinding.root)
            .setNeutralButton("Clear History") { _, _ ->
                app.repository.clearHistory()
                Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showDownloadsDialog() {
        val panelBinding = DialogListPanelBinding.inflate(layoutInflater)
        val adapter = DownloadsAdapter(
            items = app.downloader.downloads.value,
            onPrimaryAction = { record ->
                when (record.status) {
                    DownloadStatus.RUNNING, DownloadStatus.QUEUED -> app.downloader.pause(record.id)
                    DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELED ->
                        app.downloader.resume(record.id)
                    DownloadStatus.COMPLETED -> openCompletedDownload(record)
                }
            },
            onRemove = { record ->
                app.downloader.remove(record.id)
            }
        )
        panelBinding.panelRecyclerView.layoutManager = LinearLayoutManager(this)
        panelBinding.panelRecyclerView.adapter = adapter
        panelBinding.tvEmptyList.visibility =
            if (app.downloader.downloads.value.isEmpty()) View.VISIBLE else View.GONE

        val observerJob = lifecycleScope.launch {
            app.downloader.downloads.collect { list ->
                adapter.updateItems(list)
                panelBinding.tvEmptyList.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Downloads (Multi-Connection • Ctrl+J)")
            .setView(panelBinding.root)
            .setNeutralButton("System Downloads") { _, _ ->
                runCatching {
                    startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
                }
            }
            .setPositiveButton("Close", null)
            .setOnDismissListener {
                observerJob.cancel()
            }
            .show()
    }

    private fun openCompletedDownload(record: DownloadRecord) {
        val target = record.savedPathOrUri
        if (target.isBlank()) {
            runCatching {
                startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
            }
            return
        }
        val isApk = record.filename.endsWith(".apk", ignoreCase = true) ||
            record.mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)
        if (isApk && !target.startsWith("content://")) {
            val file = File(target)
            if (file.exists()) {
                promptInstallApk(file)
                return
            }
        }
        if (isApk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                this,
                "Allow install unknown apps for Dextop, then tap Open again",
                Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            return
        }
        runCatching {
            val uri = if (target.startsWith("content://")) {
                Uri.parse(target)
            } else {
                FileProvider.getUriForFile(this, "${packageName}.fileprovider", File(target))
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, record.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }.onFailure {
            Toast.makeText(this, "Saved in Downloads: ${record.filename}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun maybeRunStartupUpdateCheck() {
        if (!UpdateChecker.shouldRunPeriodicCheck(this)) return
        lifecycleScope.launch {
            val update = UpdateChecker.checkForUpdate()
            UpdateChecker.markChecked(this@BrowserActivity)
            if (update != null && !isFinishing && !isDestroyed) {
                showUpdateAvailableDialog(update)
            }
        }
    }

    private fun showEngineUpdaterDialog() {
        val updBinding = DialogEngineUpdaterBinding.inflate(layoutInflater)
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        var latestReport: EngineUpdateReport? = null

        updBinding.tvEngineBundledInfo.text = buildString {
            append("• Dextop App: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n")
            append("• GeckoEngine: GeckoView ${BuildConfig.GECKOVIEW_VERSION}\n")
            append("• Desktop UA: Firefox ${BuildConfig.FIREFOX_VERSION} (True Stealth: ${if (app.adblockManager.status.value.stealthModeEnabled) "On" else "Off"})")
        }

        val currentChannel = GeckoEngineUpdater.getSelectedChannel(this)
        when (currentChannel) {
            GeckoEngineChannel.RELEASE -> updBinding.rbEngineRelease.isChecked = true
            GeckoEngineChannel.NIGHTLY -> updBinding.rbEngineNightly.isChecked = true
        }

        fun runCheck() {
            updBinding.pbEngineCheck.visibility = View.VISIBLE
            updBinding.btnEngineInstallApk.isEnabled = false
            updBinding.tvEngineRemoteStatus.text = "Checking Mozilla Maven & GitHub Releases…"
            lifecycleScope.launch {
                val report = GeckoEngineUpdater.checkEngineAndAppStatus(this@BrowserActivity)
                if (isFinishing || isDestroyed) return@launch
                latestReport = report
                updBinding.pbEngineCheck.visibility = View.GONE
                UpdateChecker.markChecked(this@BrowserActivity)

                val remoteApp = report.remoteAppInfo
                updBinding.tvEngineRemoteStatus.text = buildString {
                    append("• Upstream (${report.channel.label}): ${report.upstreamGeckoVersion ?: "unavailable"}")
                    if (report.hasUpstreamEngineUpdate) append(" (Newer!)")
                    append("\n• Latest GitHub APK: ")
                    if (remoteApp != null) {
                        val codePart = if (remoteApp.versionCode > 0) "code ${remoteApp.versionCode}" else "GitHub release"
                        append("${remoteApp.tag} ($codePart)")
                        if (remoteApp.geckoviewVersion.isNotBlank()) {
                            append(" · GeckoView ${remoteApp.geckoviewVersion}")
                        }
                        if (report.hasAppApkUpdate) append(" — Ready to install!")
                    } else {
                        append("unavailable")
                    }
                }
                updBinding.btnEngineInstallApk.isEnabled = report.hasAppApkUpdate
                updBinding.btnEngineInstallApk.text = if (report.hasAppApkUpdate && remoteApp != null) {
                    "Download & Install ${remoteApp.tag}"
                } else {
                    "Up to Date"
                }
            }
        }

        updBinding.rgEngineChannel.setOnCheckedChangeListener { _, checkedId ->
            val next = if (checkedId == R.id.rbEngineNightly) {
                GeckoEngineChannel.NIGHTLY
            } else {
                GeckoEngineChannel.RELEASE
            }
            GeckoEngineUpdater.setSelectedChannel(this, next)
            runCheck()
        }

        updBinding.btnEngineRecheck.setOnClickListener { runCheck() }
        updBinding.btnEngineInstallApk.setOnClickListener {
            val info = latestReport?.remoteAppInfo ?: return@setOnClickListener
            dialog.dismiss()
            startUpdateDownload(info)
        }
        updBinding.btnEngineBuildWorkflow.setOnClickListener {
            dialog.dismiss()
            tabManager.openNewTab(
                initialUrl = GeckoEngineUpdater.WORKFLOW_DISPATCH_URL,
                isPrivate = false,
                desktopMode = dexState.effectiveDesktopUserAgent,
                select = true
            )
        }

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("GeckoEngine & Browser Updater")
            .setView(updBinding.root)
            .setPositiveButton("Close", null)
            .show()

        runCheck()
    }

    private fun showUpdateAvailableDialog(info: RemoteVersionInfo) {
        val latestLabel = if (info.versionCode > 0) {
            "v${info.versionName} (${info.versionCode})"
        } else {
            "v${info.versionName}"
        }
        val message = buildString {
            append("Current: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
            append("Latest: $latestLabel\n\n")
            if (info.releaseNotes.isNotBlank()) {
                append(info.releaseNotes)
            } else {
                append("A new Dextop APK release is available.")
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Update Available (${info.tag})")
            .setMessage(message)
            .setNegativeButton("Later", null)
            .setPositiveButton("Download & Install") { _, _ ->
                startUpdateDownload(info)
            }
            .show()
    }

    private fun startUpdateDownload(info: RemoteVersionInfo) {
        Toast.makeText(this, "Downloading Dextop ${info.tag}…", Toast.LENGTH_SHORT).show()
        val filename = "Dextop-${info.tag}-release.apk"
        val appCtx = applicationContext
        app.downloader.enqueue(
            url = info.apkUrl,
            filename = filename,
            mimeType = "application/vnd.android.package-archive"
        ) { completed ->
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                val apkFile = File(completed.savedPathOrUri)
                if (!apkFile.exists()) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appCtx,
                            "Update downloaded to Downloads: ${completed.filename}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@launch
                }
                val valid = UpdateChecker.verifyDownloadedApk(apkFile, info.sha256Url)
                if (!valid) {
                    runCatching { apkFile.delete() }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appCtx,
                            "APK checksum verification failed!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        promptInstallApk(apkFile)
                    } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                        appCtx.packageManager.canRequestPackageInstalls()
                    ) {
                        runCatching {
                            appCtx.startActivity(UpdateChecker.buildApkInstallIntent(appCtx, apkFile))
                        }
                    } else {
                        Toast.makeText(
                            appCtx,
                            "Verified update ready in Downloads: ${completed.filename}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        showDownloadsDialog()
    }

    private fun promptInstallApk(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                this,
                "Allow install unknown apps for Dextop, then tap Open in Downloads",
                Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            return
        }
        runCatching {
            startActivity(UpdateChecker.buildApkInstallIntent(this, apkFile))
        }.onFailure { err ->
            Toast.makeText(
                this,
                "Unable to launch installer: ${err.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showDexModeDialog() {
        val options = arrayOf(
            "Auto (Desktop on Samsung DeX / wide displays)",
            "Always Desktop (Default)",
            "Mobile"
        )
        val currentIdx = app.repository.desktopModePreference.ordinal
        MaterialAlertDialogBuilder(this)
            .setTitle("DeX & Viewport Mode")
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                app.repository.desktopModePreference = DesktopModePreference.entries[which]
                refreshDexEnvironment()
                tabManager.applyPreferenceDesktopModeToAllTabs(dexState.effectiveDesktopUserAgent)
                tabManager.activeTab()?.session?.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toggleDesktopModeFromUi() {
        val enabled = tabManager.toggleDesktopModeForActiveTab() ?: return
        if (enabled &&
            app.repository.desktopModePreference == DesktopModePreference.AUTO_DEX &&
            !dexState.effectiveDesktopUserAgent
        ) {
            app.repository.desktopModePreference = DesktopModePreference.ALWAYS_DESKTOP
            refreshDexEnvironment()
        }
        Toast.makeText(
            this,
            if (enabled) "Desktop site enabled" else "Mobile site enabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showSearchEngineDialog() {
        val engines = SearchEngine.entries
        val labels = engines.map { it.label }.toTypedArray()
        val currentIdx = engines.indexOf(app.repository.searchEngine)
        MaterialAlertDialogBuilder(this)
            .setTitle("Default Search Engine")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                app.repository.searchEngine = engines[which]
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showNewTabPageDialog() {
        val dialogBinding = DialogNewTabPageBinding.inflate(layoutInflater)
        val currentHome = app.repository.homeUrl
        val activeUrl = tabManager.activeTab()?.url.orEmpty().trim()
        val hasUsableCurrent = activeUrl.startsWith("http://", ignoreCase = true) ||
            activeUrl.startsWith("https://", ignoreCase = true)

        dialogBinding.etNewTabUrl.setText(currentHome)
        dialogBinding.rbNewTabCurrent.visibility = if (hasUsableCurrent) View.VISIBLE else View.GONE
        if (hasUsableCurrent) {
            dialogBinding.rbNewTabCurrent.text = "Use Current Page (${UrlResolver.displayHost(activeUrl).ifBlank { activeUrl }})"
        }

        val initialPresetId = when (currentHome.trim().trimEnd('/').lowercase()) {
            "https://www.google.com", "https://google.com" -> R.id.rbNewTabGoogle
            "https://duckduckgo.com" -> R.id.rbNewTabDuckDuckGo
            "https://search.brave.com" -> R.id.rbNewTabBrave
            "https://www.startpage.com", "https://startpage.com" -> R.id.rbNewTabStartpage
            "about:blank" -> R.id.rbNewTabBlank
            else -> R.id.rbNewTabCustom
        }
        dialogBinding.rgNewTabPresets.check(initialPresetId)

        var updatingProgrammatically = false
        dialogBinding.rgNewTabPresets.setOnCheckedChangeListener { _, checkedId ->
            if (updatingProgrammatically) return@setOnCheckedChangeListener
            val presetUrl = when (checkedId) {
                R.id.rbNewTabCurrent -> activeUrl
                R.id.rbNewTabGoogle -> SearchEngine.GOOGLE.homePageUrl
                R.id.rbNewTabDuckDuckGo -> SearchEngine.DUCKDUCKGO.homePageUrl
                R.id.rbNewTabBrave -> SearchEngine.BRAVE.homePageUrl
                R.id.rbNewTabStartpage -> SearchEngine.STARTPAGE.homePageUrl
                R.id.rbNewTabBlank -> UrlResolver.BLANK_PAGE_URL
                else -> return@setOnCheckedChangeListener
            }
            updatingProgrammatically = true
            dialogBinding.etNewTabUrl.setText(presetUrl)
            dialogBinding.etNewTabUrl.setSelection(presetUrl.length)
            updatingProgrammatically = false
        }

        dialogBinding.etNewTabUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (updatingProgrammatically) return
                updatingProgrammatically = true
                dialogBinding.rgNewTabPresets.check(R.id.rbNewTabCustom)
                updatingProgrammatically = false
            }
        })

        MaterialAlertDialogBuilder(this)
            .setTitle("New Tab & Home Page")
            .setView(dialogBinding.root)
            .setNeutralButton("Reset Default") { _, _ ->
                app.repository.homeUrl = UrlResolver.DEFAULT_HOME_URL
                Toast.makeText(this, "New Tab reset to ${UrlResolver.DEFAULT_HOME_URL}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val resolved = UrlResolver.resolveNewTabPageUrl(dialogBinding.etNewTabUrl.text?.toString().orEmpty())
                app.repository.homeUrl = resolved
                Toast.makeText(this, "New Tab page saved: $resolved", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showShortcutsHelpDialog() {
        val shortcutsText = """
            Tabs & Windows
            • Ctrl + T : New tab
            • Ctrl + Shift + N : New private tab
            • Ctrl + N : New DeX window
            • Ctrl + W / Ctrl + F4 : Close tab
            • Ctrl + Shift + T : Reopen closed tab
            • Ctrl + Shift + A : Search open tabs
            • Ctrl + Tab / Ctrl + Shift + Tab : Switch tabs
            • Ctrl + 1..9 : Jump to tab
            • Middle-click tab : Close tab
            • Right-click / Long-press tab : Pin & close left/right tabs

            Navigation & View
            • Ctrl + L / Alt + D / F6 : Focus address bar
            • Ctrl + R / F5 : Reload (Shift for hard reload)
            • Alt + Left / Alt + Right : Back / Forward
            • Ctrl + F : Find in page
            • Ctrl + + / Ctrl + - / Ctrl + 0 : Zoom
            • Ctrl + D : Bookmark page
            • Ctrl + Shift + B : Toggle Bookmarks Bar
            • Ctrl + H : History  |  Ctrl + J : Downloads
            • F11 : Fullscreen  |  Esc : Exit / Dismiss
        """.trimIndent()

        MaterialAlertDialogBuilder(this)
            .setTitle("Samsung DeX Keyboard Shortcuts")
            .setMessage(shortcutsText)
            .setPositiveButton("Got it", null)
            .show()
    }

    private fun updateTabStripScrollButtons() {
        val recycler = binding.tabStripRecycler
        val canLeft = recycler.canScrollHorizontally(-1)
        val canRight = recycler.canScrollHorizontally(1)
        val hasOverflow = canLeft || canRight

        binding.btnTabScrollLeft.visibility = if (hasOverflow) View.VISIBLE else View.GONE
        binding.btnTabScrollRight.visibility = if (hasOverflow) View.VISIBLE else View.GONE
        binding.btnTabScrollLeft.isEnabled = canLeft
        binding.btnTabScrollRight.isEnabled = canRight
        binding.btnTabScrollLeft.alpha = if (canLeft) 1.0f else 0.35f
        binding.btnTabScrollRight.alpha = if (canRight) 1.0f else 0.35f
    }

    private fun showTabContextMenu(tabId: String, anchor: View, onMutated: () -> Unit = {}) {
        val tabs = tabManager.tabs.value
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val tab = tabs[idx]

        val hasLeftTargets = TabManager.computeBulkCloseTargets(
            tabs, idx, BulkCloseDirection.LEFT
        ) { it.isPinned }.isNotEmpty()
        val hasRightTargets = TabManager.computeBulkCloseTargets(
            tabs, idx, BulkCloseDirection.RIGHT
        ) { it.isPinned }.isNotEmpty()
        val hasOtherTargets = TabManager.computeBulkCloseTargets(
            tabs, idx, BulkCloseDirection.OTHERS
        ) { it.isPinned }.isNotEmpty()

        val menu = PopupMenu(this, anchor)
        val isActiveTab = tab.id == tabManager.activeTabId.value
        menu.menu.add(0, 6, 0, "Reload tab")
        menu.menu.add(0, 7, 1, "Duplicate tab")
        menu.menu.add(0, 8, 2, if (tab.isMuted) "Unmute tab" else "Mute tab")
        menu.menu.add(0, 9, 3, "Put tab to sleep").isEnabled = !isActiveTab && !tab.isHibernated
        menu.menu.add(0, 1, 4, if (tab.isPinned) "Unpin tab" else "Pin tab")
        menu.menu.add(0, 2, 5, "Close tab")
        menu.menu.add(0, 3, 6, "Close tabs to the left").isEnabled = hasLeftTargets
        menu.menu.add(0, 4, 7, "Close tabs to the right").isEnabled = hasRightTargets
        menu.menu.add(0, 5, 8, "Close other tabs").isEnabled = hasOtherTargets

        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                6 -> {
                    tabManager.reloadTab(tabId, bypassCache = false)
                    onMutated()
                    true
                }
                7 -> {
                    tabManager.duplicateTab(tabId)
                    onMutated()
                    true
                }
                8 -> {
                    val muted = tabManager.toggleMuteTab(tabId)
                    if (muted != null) {
                        Toast.makeText(
                            this,
                            if (muted) "Tab muted" else "Tab unmuted",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    onMutated()
                    true
                }
                9 -> {
                    if (tabManager.hibernateTab(tabId)) {
                        Toast.makeText(this, "Tab put to sleep", Toast.LENGTH_SHORT).show()
                    }
                    onMutated()
                    true
                }
                1 -> {
                    val pinned = tabManager.togglePinTab(tabId)
                    if (pinned != null) {
                        Toast.makeText(
                            this,
                            if (pinned) "Tab pinned" else "Tab unpinned",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    onMutated()
                    true
                }
                2 -> {
                    closeTabWithUndo(tabId)
                    onMutated()
                    true
                }
                3 -> {
                    val count = tabManager.closeTabsToLeft(tabId)
                    Toast.makeText(this, "Closed $count tab(s) to the left", Toast.LENGTH_SHORT).show()
                    onMutated()
                    true
                }
                4 -> {
                    val count = tabManager.closeTabsToRight(tabId)
                    Toast.makeText(this, "Closed $count tab(s) to the right", Toast.LENGTH_SHORT).show()
                    onMutated()
                    true
                }
                5 -> {
                    val count = tabManager.closeOtherTabs(tabId)
                    Toast.makeText(this, "Closed $count other tab(s)", Toast.LENGTH_SHORT).show()
                    onMutated()
                    true
                }
                else -> false
            }
        }
        menu.show()
    }

    private fun showSearchTabsDialog() {
        val searchBinding = DialogTabSearchBinding.inflate(layoutInflater)
        lateinit var dialog: androidx.appcompat.app.AlertDialog

        var currentQuery = ""
        lateinit var adapter: TabSearchAdapter

        fun renderFilteredTabs(tabs: List<com.dextop.browser.tabs.BrowserTab>, activeId: String?) {
            val filtered = TabManager.filterTabsByQuery(tabs, currentQuery)
            adapter.update(filtered, activeId)
            searchBinding.tvTabSearchCount.text = if (currentQuery.isBlank()) {
                "${tabs.size} open tab(s)"
            } else {
                "Showing ${filtered.size} of ${tabs.size} open tab(s)"
            }
            searchBinding.tvTabSearchEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }

        adapter = TabSearchAdapter(
            items = tabManager.tabs.value,
            activeTabId = tabManager.activeTabId.value,
            onSelectTab = { tab ->
                tabManager.selectTab(tab.id)
                val pos = tabManager.tabs.value.indexOfFirst { it.id == tab.id }
                if (pos >= 0) {
                    binding.tabStripRecycler.post {
                        binding.tabStripRecycler.smoothScrollToPosition(pos)
                    }
                }
                dialog.dismiss()
            },
            onTogglePin = { tab ->
                tabManager.togglePinTab(tab.id)
                renderFilteredTabs(tabManager.tabs.value, tabManager.activeTabId.value)
            },
            onCloseTab = { tab ->
                tabManager.closeTab(tab.id, dexState.effectiveDesktopUserAgent)
                renderFilteredTabs(tabManager.tabs.value, tabManager.activeTabId.value)
            },
            onContextMenu = { tab, anchor ->
                showTabContextMenu(tab.id, anchor) {
                    renderFilteredTabs(tabManager.tabs.value, tabManager.activeTabId.value)
                }
            }
        )

        searchBinding.rvTabSearch.layoutManager = LinearLayoutManager(this)
        searchBinding.rvTabSearch.adapter = adapter
        renderFilteredTabs(tabManager.tabs.value, tabManager.activeTabId.value)

        val observerJob = lifecycleScope.launch {
            combine(tabManager.tabs, tabManager.activeTabId) { tabs, activeId ->
                tabs to activeId
            }.collect { (tabs, activeId) ->
                renderFilteredTabs(tabs, activeId)
            }
        }

        searchBinding.etTabSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentQuery = s?.toString().orEmpty()
                renderFilteredTabs(tabManager.tabs.value, tabManager.activeTabId.value)
            }
        })

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Search Open Tabs")
            .setView(searchBinding.root)
            .setPositiveButton("Close", null)
            .setOnDismissListener { observerJob.cancel() }
            .show()

        searchBinding.etTabSearch.requestFocus()
        showKeyboard(searchBinding.etTabSearch)
    }

    private fun isDefaultBrowser(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                return roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)
            }
        }
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        val resolved = packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == packageName
    }

    private fun promptDefaultBrowser() {
        if (isDefaultBrowser()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Default Browser")
                .setMessage("Dextop is already set as your default browser.")
                .setNegativeButton("Open System Settings") { _, _ ->
                    openDefaultAppsSettings()
                }
                .setPositiveButton("OK", null)
                .show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                runCatching {
                    val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
                    requestBrowserRoleLauncher.launch(intent)
                }.onFailure {
                    openDefaultAppsSettings()
                }
                return
            }
        }
        openDefaultAppsSettings()
    }

    private fun openDefaultAppsSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, "Unable to open Default Apps settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildWebDebugReport(): String {
        val active = tabManager.activeTab()
        val s = app.adblockManager.status.value
        val allowlisted = active?.url?.let { !app.adblockManager.isProtectedForUrl(it) } ?: false
        val uaOvr = active?.session?.settings?.userAgentOverride ?: "native"
        val tp = active?.session?.settings?.useTrackingProtection
        val ohttpLabel = if (s.isOhttpDnsActive) ", ohttp=true(${s.obliviousDnsPreset.name})" else ", ohttp=false"
        val env = "Shields: global=${s.globalEnabled}, strictEtp=${s.strictEtpEnabled}, fp=${s.fingerprintingMode.name}, stealth=${s.stealthModeEnabled}, preset=${s.identityPreset.name}, langFp=${s.preventLanguageFingerprinting}, dns=${s.secureDnsMode.name}(${s.secureDnsProvider.name})$ohttpLabel, siteAllowlisted=$allowlisted, tp=$tp, uaOverride=$uaOvr"
        return WebDebugLogger.buildReport(
            activeUrl = active?.url,
            isDesktopMode = active?.isDesktopMode ?: dexState.effectiveDesktopUserAgent,
            envSummary = env
        )
    }

    private fun showWebDebugDialog() {
        val dbgBinding = DialogWebDebugBinding.inflate(layoutInflater)
        dbgBinding.switchWebDebugCapture.isChecked = WebDebugLogger.isEnabled(this)

        fun renderLog() {
            dbgBinding.tvWebDebugLog.text = buildWebDebugReport()
            dbgBinding.svWebDebugLog.post {
                dbgBinding.svWebDebugLog.fullScroll(View.FOCUS_DOWN)
            }
        }
        renderLog()

        dbgBinding.switchWebDebugCapture.setOnCheckedChangeListener { _, isChecked ->
            app.adblockManager.setWebDebugEnabled(isChecked)
            renderLog()
            if (isChecked) {
                Toast.makeText(
                    this,
                    "Web debug capture ON — reload tab and reproduce the error",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        dbgBinding.btnWebDebugCopy.setOnClickListener {
            val report = buildWebDebugReport()
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Dextop Web Debug Log", report))
            Toast.makeText(this, "Copied Web Debug Log to clipboard", Toast.LENGTH_SHORT).show()
        }

        dbgBinding.btnWebDebugSave.setOnClickListener {
            val report = buildWebDebugReport()
            val savedPath = runCatching {
                CrashLogger.saveToDownloadsFolder(
                    context = this,
                    fileName = "dextop-web-debug-${System.currentTimeMillis()}.txt",
                    content = report
                )
            }.getOrElse { err ->
                "Failed: ${err.message}"
            }
            Toast.makeText(this, "Saved: $savedPath", Toast.LENGTH_LONG).show()
        }

        dbgBinding.btnWebDebugClear.setOnClickListener {
            WebDebugLogger.clear()
            renderLog()
        }

        val collectJob = lifecycleScope.launch {
            WebDebugLogger.logVersion.collect {
                renderLog()
            }
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Web Debug Log")
            .setView(dbgBinding.root)
            .setPositiveButton("Reload Tab") { _, _ ->
                tabManager.reloadActiveTab(bypassCache = true)
            }
            .setNegativeButton("Close", null)
            .setOnDismissListener {
                collectJob.cancel()
            }
            .show()
    }

    private fun openDiagnosticsViewer() {
        val lastReport = CrashLogger.readLastCrashReport(this)
        val report = lastReport ?: CrashLogger.buildCrashReport(
            context = this,
            kind = "DIAGNOSTIC_SNAPSHOT",
            threadName = Thread.currentThread().name,
            throwable = null,
            extraMessage = "No crashes or errors recorded in v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}). Manual diagnostic export from browser menu."
        )
        val savedPath = runCatching {
            CrashLogger.saveToDownloadsFolder(
                context = this,
                fileName = "dextop-diagnostic-${System.currentTimeMillis()}.txt",
                content = report
            )
        }.getOrElse { err ->
            "Failed to save to Download/Dextop: ${err.message}"
        }
        startActivity(Intent(this, CrashActivity::class.java).apply {
            putExtra(CrashActivity.EXTRA_REPORT, report)
            putExtra(CrashActivity.EXTRA_SAVED_PATH, savedPath)
        })
    }

    override fun onExternalDownload(response: WebResponse, pageUrl: String?, isPrivate: Boolean) {
        val contentType = response.headers.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
        if (ExtensionManager.isXpiDownload(response.uri, contentType)) {
            runCatching { response.body?.close() }
            Toast.makeText(this, "Preparing Firefox extension install…", Toast.LENGTH_SHORT).show()
            app.extensionManager.installFromUri(response.uri) { result ->
                handleExtensionInstallResult(result)
            }
            return
        }
        val record = DownloadHelper.enqueueDownload(
            context = this,
            response = response,
            repository = app.repository,
            refererUrl = pageUrl,
            isPrivate = isPrivate
        )
        if (record != null) {
            Toast.makeText(this, "Downloading ${record.filename}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleExtensionInstallResult(result: Result<WebExtension>) {
        result.onSuccess { ext ->
            val name = ext.metaData?.name?.takeIf { it.isNotBlank() } ?: ext.id
            Toast.makeText(this, "Installed extension: $name", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(
                this,
                "Extension install failed: ${err.message ?: "Invalid or unsigned add-on"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun showExtensionsDialog() {
        app.extensionManager.refreshExtensions()
        val extBinding = DialogExtensionsBinding.inflate(layoutInflater)
        lateinit var dialog: androidx.appcompat.app.AlertDialog

        val adapter = ExtensionsAdapter(
            items = app.extensionManager.extensions.value,
            actions = app.extensionManager.actions.value,
            onToggleEnabled = { ext, enabled ->
                app.extensionManager.setEnabled(ext, enabled)
            },
            onTogglePrivate = { ext, allowed ->
                app.extensionManager.setAllowedInPrivate(ext, allowed)
            },
            onOpenAction = { ext ->
                dialog.dismiss()
                app.extensionManager.triggerActionOrOptions(ext)
            },
            onOpenOptions = { ext ->
                dialog.dismiss()
                app.extensionManager.openOptionsPage(ext, fallbackToPopup = true)
            },
            onUninstall = { ext ->
                val label = ext.metaData?.name?.takeIf { it.isNotBlank() } ?: ext.id
                MaterialAlertDialogBuilder(this)
                    .setTitle("Remove Extension?")
                    .setMessage("Uninstall $label from Dextop?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ ->
                        app.extensionManager.uninstall(ext)
                    }
                    .show()
            }
        )

        extBinding.rvExtensions.layoutManager = LinearLayoutManager(this)
        extBinding.rvExtensions.adapter = adapter
        extBinding.tvExtensionsEmpty.visibility =
            if (app.extensionManager.extensions.value.isEmpty()) View.VISIBLE else View.GONE

        val observerJob = lifecycleScope.launch {
            combine(app.extensionManager.extensions, app.extensionManager.actions) { list, acts ->
                list to acts
            }.collect { (list, acts) ->
                adapter.update(list, acts)
                extBinding.tvExtensionsEmpty.visibility =
                    if (list.isEmpty()) View.VISIBLE else View.GONE
            }
        }

        extBinding.btnBrowseAmo.setOnClickListener {
            dialog.dismiss()
            tabManager.openNewTab(
                initialUrl = "https://addons.mozilla.org/en-US/firefox/",
                isPrivate = false,
                desktopMode = true,
                select = true
            )
        }

        extBinding.btnInstallXpiFile.setOnClickListener {
            pickXpiLauncher.launch(
                arrayOf(
                    "application/x-xpinstall",
                    "application/zip",
                    "application/octet-stream",
                    "*/*"
                )
            )
        }

        extBinding.btnPopularAddons.setOnClickListener {
            showPopularAddonsDialog()
        }

        extBinding.btnInstallExtUrl.setOnClickListener {
            val raw = extBinding.etExtensionUrl.text?.toString().orEmpty().trim()
            if (raw.isEmpty()) {
                Toast.makeText(this, "Enter an AMO link, slug, or .xpi URL", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            installExtensionFromSlugOrUrl(raw) {
                extBinding.etExtensionUrl.setText("")
            }
        }

        dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Firefox Extensions")
            .setView(extBinding.root)
            .setPositiveButton("Close", null)
            .setOnDismissListener { observerJob.cancel() }
            .show()
    }

    private fun showPopularAddonsDialog() {
        val recommendations = ExtensionManager.RECOMMENDED_ADDONS
        val labels = recommendations.map { "${it.title} — ${it.summary}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Popular Firefox Add-ons")
            .setItems(labels) { _, which ->
                val chosen = recommendations[which]
                installExtensionFromSlugOrUrl(chosen.slug)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun installExtensionFromSlugOrUrl(slugOrUrl: String, onStarted: () -> Unit = {}) {
        Toast.makeText(this, "Resolving Firefox extension package…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val resolved = app.extensionManager.resolveAmoXpiUrl(slugOrUrl)
            if (resolved.isNullOrBlank()) {
                Toast.makeText(
                    this@BrowserActivity,
                    "Could not find extension package for \"$slugOrUrl\"",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            onStarted()
            app.extensionManager.installFromUri(resolved) { result ->
                handleExtensionInstallResult(result)
            }
        }
    }

    override fun showExtensionInstallPrompt(
        extension: WebExtension,
        permissions: Array<out String>,
        origins: Array<out String>,
        dataCollectionPermissions: Array<out String>,
        result: GeckoResult<WebExtension.PermissionPromptResponse>
    ) {
        if (isFinishing || isDestroyed) {
            result.complete(WebExtension.PermissionPromptResponse(false, false, false))
            return
        }
        val meta = extension.metaData
        val title = meta?.name?.takeIf { it.isNotBlank() } ?: extension.id
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(20), dpToPx(8), dpToPx(20), 0)
        }
        val allowPrivateCheck = CheckBox(this).apply {
            text = "Allow this extension in Private tabs"
            isChecked = false
        }
        val permLines = buildString {
            append("Add \"$title\" (${meta?.version ?: "latest"})?\n\n")
            val combined = (permissions.toList() + origins.toList()).distinct().take(10)
            if (combined.isNotEmpty()) {
                append("Requested permissions:\n")
                combined.forEach { append("• $it\n") }
            } else {
                append("No special site permissions requested.\n")
            }
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Add Firefox Extension")
            .setMessage(permLines.trim())
            .setView(container.apply { addView(allowPrivateCheck) })
            .setPositiveButton("Add") { _, _ ->
                result.complete(
                    WebExtension.PermissionPromptResponse(
                        true,
                        allowPrivateCheck.isChecked,
                        true
                    )
                )
            }
            .setNegativeButton("Cancel") { _, _ ->
                result.complete(WebExtension.PermissionPromptResponse(false, false, false))
            }
            .setOnCancelListener {
                result.complete(WebExtension.PermissionPromptResponse(false, false, false))
            }
            .show()

        meta?.icon?.getBitmap(96)?.accept(
            { bmp ->
                if (bmp != null && dialog.isShowing) {
                    dialog.setIcon(android.graphics.drawable.BitmapDrawable(resources, bmp))
                }
            },
            { _ -> }
        )
    }

    override fun showExtensionPermissionPrompt(
        title: String,
        extension: WebExtension,
        permissions: Array<out String>,
        origins: Array<out String>,
        result: GeckoResult<AllowOrDeny>
    ) {
        if (isFinishing || isDestroyed) {
            result.complete(AllowOrDeny.DENY)
            return
        }
        val name = extension.metaData?.name?.takeIf { it.isNotBlank() } ?: extension.id
        val combined = (permissions.toList() + origins.toList()).distinct().take(10)
        val body = buildString {
            append("$name requests additional permissions:\n\n")
            combined.forEach { append("• $it\n") }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(body.trim())
            .setPositiveButton("Allow") { _, _ -> result.complete(AllowOrDeny.ALLOW) }
            .setNegativeButton("Deny") { _, _ -> result.complete(AllowOrDeny.DENY) }
            .setOnCancelListener { result.complete(AllowOrDeny.DENY) }
            .show()
    }

    override fun openExtensionTab(url: String?, select: Boolean, openSession: Boolean): GeckoSession {
        if (select) {
            val popupToDismiss = activeExtensionPopupDialog
            activeExtensionPopupDialog = null
            binding.rootContainer.post { popupToDismiss?.dismiss() }
        }
        return tabManager.openExtensionTab(
            initialUrl = url,
            desktopMode = dexState.effectiveDesktopUserAgent,
            select = select,
            openSession = openSession
        )
    }

    override fun openExtensionPopupSession(
        extension: WebExtension,
        session: GeckoSession,
        initialUrl: String?
    ) {
        activeExtensionPopupDialog?.dismiss()

        val title = extension.metaData?.name?.takeIf { it.isNotBlank() } ?: "Extension"
        var currentPopupUrl = initialUrl
        val geckoView = GeckoView(this).apply {
            // Use TextureView backend so extension popups composite reliably above the main SurfaceView on DeX.
            setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
        }
        promptHelper.attachToSession(session)
        geckoView.setSession(session)

        val progressBar = android.widget.ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(3)
            )
        }

        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            setPadding(dpToPx(8), dpToPx(2), dpToPx(8), dpToPx(2))
        }

        val hasOptionsPage = !extension.metaData?.optionsPageUrl.isNullOrBlank()
        val accentColor = ContextCompat.getColor(this, R.color.dextop_accent)
        val btnDashboard = android.widget.Button(
            this,
            null,
            android.R.attr.borderlessButtonStyle
        ).apply {
            text = "Dashboard"
            textSize = 12f
            setTextColor(accentColor)
            visibility = if (hasOptionsPage) View.VISIBLE else View.GONE
        }
        val btnOpenInTab = android.widget.Button(
            this,
            null,
            android.R.attr.borderlessButtonStyle
        ).apply {
            text = "Open in Tab"
            textSize = 12f
            setTextColor(accentColor)
        }
        actionBar.addView(btnDashboard)
        actionBar.addView(btnOpenInTab)

        val popupHeight = (resources.displayMetrics.heightPixels * 0.62f)
            .roundToInt()
            .coerceIn(dpToPx(340), dpToPx(560))

        val geckoviewWrapper = FrameLayout(this).apply {
            addView(
                geckoView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    popupHeight
                )
            )
        }

        val rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(progressBar)
            addView(actionBar)
            addView(geckoviewWrapper)
        }

        val popupDialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(rootContainer)
            .setPositiveButton("Close", null)
            .setOnDismissListener { dialog ->
                if (activeExtensionPopupDialog === dialog) {
                    activeExtensionPopupDialog = null
                }
                geckoView.releaseSession()
                app.extensionManager.unbindSessionDelegates(session)
                runCatching { session.close() }
            }
            .create()

        activeExtensionPopupDialog = popupDialog

        btnDashboard.setOnClickListener {
            geckoView.post { popupDialog.dismiss() }
            app.extensionManager.openOptionsPage(extension, fallbackToPopup = false)
        }
        btnOpenInTab.setOnClickListener {
            val targetUrl = currentPopupUrl
                ?: extension.metaData?.optionsPageUrl
                ?: extension.metaData?.baseUrl
            if (!targetUrl.isNullOrBlank()) {
                geckoView.post { popupDialog.dismiss() }
                tabManager.openNewTab(
                    initialUrl = targetUrl,
                    isPrivate = false,
                    desktopMode = dexState.effectiveDesktopUserAgent,
                    select = true
                )
            } else {
                Toast.makeText(this, "Popup URL is still loading…", Toast.LENGTH_SHORT).show()
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                currentPopupUrl = url
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                progressBar.visibility = View.GONE
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                geckoView.post { popupDialog.dismiss() }
            }
        }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank()) {
                    currentPopupUrl = url
                }
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    tabManager.openNewTab(
                        initialUrl = request.uri,
                        isPrivate = false,
                        desktopMode = dexState.effectiveDesktopUserAgent,
                        select = true
                    )
                    geckoView.post { popupDialog.dismiss() }
                    return GeckoResult.deny()
                }
                return null
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession> {
                val next = tabManager.openExtensionTab(
                    initialUrl = uri,
                    desktopMode = dexState.effectiveDesktopUserAgent,
                    select = true,
                    openSession = false
                )
                geckoView.post { popupDialog.dismiss() }
                return GeckoResult.fromValue(next)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: org.mozilla.geckoview.WebRequestError
            ): GeckoResult<String>? {
                progressBar.visibility = View.GONE
                CrashLogger.logNonFatal(
                    this@BrowserActivity,
                    "ExtensionPopupLoadError",
                    null,
                    "ext=${extension.id}, uri=$uri, code=${error.code}, category=${error.category}"
                )
                Toast.makeText(
                    this@BrowserActivity,
                    "Extension popup load issue (code ${error.code})",
                    Toast.LENGTH_SHORT
                ).show()
                return null
            }
        }

        if (!initialUrl.isNullOrBlank()) {
            session.loadUri(initialUrl)
        }

        popupDialog.show()
        popupDialog.window?.let { win ->
            val maxDialogWidth = dpToPx(520)
            val screenWidth = (resources.displayMetrics.widthPixels * 0.92f).roundToInt()
            win.setLayout(
                minOf(maxDialogWidth, screenWidth),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT
            )
            win.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    override fun activateExtensionSessionTab(session: GeckoSession): Boolean {
        val activated = tabManager.updateTabFromExtension(session, active = true)
        if (activated) {
            dismissExtensionPopup()
        }
        return activated
    }

    override fun closeExtensionSessionTab(session: GeckoSession): Boolean =
        tabManager.closeTabBySession(session, dexState.effectiveDesktopUserAgent)

    override fun activeExtensionTargetSession(): GeckoSession? = tabManager.activeTab()?.session

    override fun dismissExtensionPopup() {
        val popup = activeExtensionPopupDialog ?: return
        activeExtensionPopupDialog = null
        binding.rootContainer.post { popup.dismiss() }
    }

    override fun notifyExtensionEvent(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun browserTabManager(): TabManager = tabManager

    override fun captureViewportBitmap(): GeckoResult<Bitmap>? = binding.geckoView.capturePixels()

    override fun defaultDesktopMode(): Boolean = when (app.repository.desktopModePreference) {
        DesktopModePreference.ALWAYS_DESKTOP -> true
        DesktopModePreference.MOBILE -> false
        DesktopModePreference.AUTO_DEX ->
            tabManager.activeTab()?.isDesktopMode ?: dexState.effectiveDesktopUserAgent
    }

    private fun showMcpServerDialog() {
        val mcpBinding = DialogMcpBinding.inflate(layoutInflater)

        fun renderMcpState() {
            val s = app.mcpServer.state.value
            mcpBinding.tvMcpStatus.text = if (s.running) {
                "Running on ${s.endpointUrl}"
            } else {
                "MCP Server stopped"
            }
            mcpBinding.switchMcpEnabled.setOnCheckedChangeListener(null)
            mcpBinding.switchMcpEnabled.isChecked = s.running
            mcpBinding.switchMcpEnabled.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    app.mcpServer.start()
                } else {
                    app.mcpServer.stop(disablePref = true)
                }
                DextopMcpService.syncServiceState(this, app.mcpServer.state.value)
                renderMcpState()
            }

            mcpBinding.switchMcpAuth.setOnCheckedChangeListener(null)
            mcpBinding.switchMcpAuth.isChecked = s.requireAuth
            mcpBinding.switchMcpAuth.setOnCheckedChangeListener { _, isChecked ->
                app.mcpServer.setRequireAuth(isChecked)
                renderMcpState()
            }

            mcpBinding.switchMcpKeepAlive.setOnCheckedChangeListener(null)
            mcpBinding.switchMcpKeepAlive.isChecked = s.keepAliveBackground
            mcpBinding.switchMcpKeepAlive.setOnCheckedChangeListener { _, isChecked ->
                app.mcpServer.setKeepAliveBackground(isChecked)
                DextopMcpService.syncServiceState(this, app.mcpServer.state.value)
                renderMcpState()
            }

            mcpBinding.tvMcpConfigPreview.text = DextopMcpServer.buildAntigravityConfigSnippet(s)
        }

        renderMcpState()

        mcpBinding.btnMcpCopyUrl.setOnClickListener {
            copyToClipboard("Dextop MCP URL", app.mcpServer.state.value.endpointUrl)
        }
        mcpBinding.btnMcpCopyAuth.setOnClickListener {
            val s = app.mcpServer.state.value
            if (!s.requireAuth || s.authToken.isBlank()) {
                Toast.makeText(this, "Bearer auth is disabled", Toast.LENGTH_SHORT).show()
            } else {
                copyToClipboard("MCP Auth Header", "Bearer ${s.authToken}", isSensitive = true)
            }
        }
        mcpBinding.btnMcpCopyJson.setOnClickListener {
            val snippet = DextopMcpServer.buildAntigravityConfigSnippet(app.mcpServer.state.value)
            copyToClipboard("mcp_config.json", snippet, isSensitive = true)
        }
        mcpBinding.btnMcpRegenToken.setOnClickListener {
            app.mcpServer.regenerateToken()
            renderMcpState()
            Toast.makeText(this, "Generated new Bearer token", Toast.LENGTH_SHORT).show()
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("Antigravity Go MCP Server")
            .setView(mcpBinding.root)
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showGeminiAgentDialog() {
        val agentBinding = DialogGeminiAgentBinding.inflate(layoutInflater)
        val snap = app.geminiMcpBridge.status.value
        val cfg = snap.config

        agentBinding.switchGeminiAgentEnabled.isChecked = cfg.enabled
        agentBinding.switchBuiltInWorkspaceTools.isChecked = cfg.builtInToolsEnabled
        agentBinding.etAgentWorkspaceRoot.setText(cfg.workspaceRoot)
        agentBinding.etAgentMcpUrl.setText(cfg.mcpUrl)
        agentBinding.etAgentBearerToken.setText(cfg.mcpBearerToken)

        val modes = AgentAutoRunMode.entries
        agentBinding.spinnerAgentAutoRun.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            modes.map { it.label }
        )
        agentBinding.spinnerAgentAutoRun.setSelection(modes.indexOf(cfg.autoRunMode).coerceAtLeast(0))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            agentBinding.btnGrantAllFiles.visibility = View.VISIBLE
            agentBinding.btnGrantAllFiles.setOnClickListener {
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                }.onFailure {
                    runCatching {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
            }
        }

        fun persistAgentInputs() {
            val selectedMode = modes.getOrElse(agentBinding.spinnerAgentAutoRun.selectedItemPosition) {
                AgentAutoRunMode.SAFE_READ
            }
            app.geminiMcpBridge.updateConfig {
                it.copy(
                    enabled = agentBinding.switchGeminiAgentEnabled.isChecked,
                    builtInToolsEnabled = agentBinding.switchBuiltInWorkspaceTools.isChecked,
                    workspaceRoot = agentBinding.etAgentWorkspaceRoot.text?.toString().orEmpty(),
                    mcpUrl = agentBinding.etAgentMcpUrl.text?.toString().orEmpty(),
                    mcpBearerToken = agentBinding.etAgentBearerToken.text?.toString().orEmpty(),
                    autoRunMode = selectedMode
                )
            }
        }

        agentBinding.btnUseDextopMcp.setOnClickListener {
            val s = app.mcpServer.state.value
            if (!s.running) {
                app.mcpServer.start()
                DextopMcpService.syncServiceState(this, app.mcpServer.state.value)
            }
            agentBinding.etAgentMcpUrl.setText(app.mcpServer.state.value.endpointUrl)
            agentBinding.etAgentBearerToken.setText(app.mcpServer.state.value.authToken)
            persistAgentInputs()
            Toast.makeText(this, "Filled Dextop MCP Server credentials", Toast.LENGTH_SHORT).show()
        }

        val initialCount = app.geminiMcpBridge.allActiveTools().size
        agentBinding.tvAgentMcpStatus.text = "${snap.lastStatusMessage}\nActive tools: $initialCount"

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Gemini Web Agent (MCP)")
            .setView(agentBinding.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                persistAgentInputs()
                Toast.makeText(this, "Saved Gemini Web Agent settings", Toast.LENGTH_SHORT).show()
            }
            .create()

        agentBinding.btnTestAgentMcp.setOnClickListener {
            persistAgentInputs()
            agentBinding.tvAgentMcpStatus.text = "Testing MCP connection…"
            lifecycleScope.launch {
                val res = app.geminiMcpBridge.testAndDiscoverTools()
                if (!isFinishing && !isDestroyed) {
                    val count = app.geminiMcpBridge.allActiveTools().size
                    agentBinding.tvAgentMcpStatus.text = "${res.output}\nTotal active tools: $count"
                }
            }
        }

        agentBinding.btnOpenGeminiWeb.setOnClickListener {
            persistAgentInputs()
            dialog.dismiss()
            tabManager.openNewTab(
                initialUrl = "https://gemini.google.com/app",
                isPrivate = false,
                desktopMode = tabManager.activeTab()?.isDesktopMode ?: dexState.effectiveDesktopUserAgent,
                select = true
            )
        }

        dialog.show()
    }

    override fun onContextMenuRequested(
        tab: BrowserTab,
        screenX: Int,
        screenY: Int,
        element: GeckoSession.ContentDelegate.ContextElement
    ) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        val linkUri = element.linkUri
        val srcUri = element.srcUri

        if (!linkUri.isNullOrBlank()) {
            actions += "Open link in new tab" to {
                tabManager.openNewTab(
                    initialUrl = linkUri,
                    isPrivate = tab.isPrivate,
                    desktopMode = tab.isDesktopMode,
                    select = false
                )
            }
            actions += "Open link in private tab" to {
                tabManager.openNewTab(
                    initialUrl = linkUri,
                    isPrivate = true,
                    desktopMode = tab.isDesktopMode,
                    select = true
                )
            }
            if (linkUri.startsWith("http://", ignoreCase = true) ||
                linkUri.startsWith("https://", ignoreCase = true)
            ) {
                actions += "Open link in new DeX window" to {
                    val intent = Intent(this, BrowserActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = Uri.parse(linkUri)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                    }
                    startActivity(intent)
                }
            }
            actions += "Copy link address" to { copyToClipboard("Link", linkUri) }
            actions += "Download link" to {
                val record = DownloadHelper.enqueueDirectUrl(
                    context = this,
                    url = linkUri,
                    refererUrl = tab.url,
                    isPrivate = tab.isPrivate
                )
                if (record != null) {
                    Toast.makeText(this, "Downloading ${record.filename}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        if (!srcUri.isNullOrBlank()) {
            actions += "Open media in new tab" to {
                tabManager.openNewTab(
                    initialUrl = srcUri,
                    isPrivate = tab.isPrivate,
                    desktopMode = tab.isDesktopMode,
                    select = true
                )
            }
            actions += "Copy media address" to { copyToClipboard("Media URL", srcUri) }
            actions += "Download media" to {
                val record = DownloadHelper.enqueueDirectUrl(
                    context = this,
                    url = srcUri,
                    refererUrl = tab.url,
                    isPrivate = tab.isPrivate
                )
                if (record != null) {
                    Toast.makeText(this, "Downloading ${record.filename}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        if (actions.isEmpty()) return

        val labels = actions.map { it.first }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(linkUri ?: srcUri)
            .setItems(labels) { _, which -> actions[which].second.invoke() }
            .show()
    }

    private fun copyToClipboard(label: String, text: String, isSensitive: Boolean = false) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text).apply {
            if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
        }
        cm.setPrimaryClip(clip)
        Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    override fun onFullScreenChanged(tab: BrowserTab, fullScreen: Boolean) {
        if (tab.id == tabManager.activeTab()?.id) {
            setFullscreen(fullScreen)
        }
    }

    override fun onExternalUriNavigation(uri: String): Boolean {
        val lower = uri.trim().lowercase()
        if (lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("data:")
        ) {
            return false
        }
        return runCatching {
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                component = null
                selector = null
                addCategory(Intent.CATEGORY_BROWSABLE)
                removeFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
            }
            val dataScheme = intent.data?.scheme?.lowercase().orEmpty()
            if (dataScheme == "file" || dataScheme == "content" ||
                dataScheme == "javascript" || dataScheme == "data"
            ) {
                return@runCatching false
            }
            if (intent.`package` == packageName) {
                intent.`package` = null
            }
            val fallbackUrl = intent.getStringExtra("browser_fallback_url")?.trim()
                ?.takeIf {
                    it.startsWith("http://", ignoreCase = true) ||
                        it.startsWith("https://", ignoreCase = true)
                }
            val resolvedHandler = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            if (resolvedHandler == null) {
                if (fallbackUrl != null) {
                    tabManager.loadInActiveTab(fallbackUrl)
                    return@runCatching true
                }
                return@runCatching false
            }
            if (isFinishing || isDestroyed) return@runCatching false
            val targetLabel = intent.`package` ?: intent.scheme ?: "external app"
            MaterialAlertDialogBuilder(this)
                .setTitle("Open in External App?")
                .setMessage("Allow opening $targetLabel link outside Dextop?")
                .setPositiveButton("Open") { _, _ ->
                    runCatching { startActivity(intent) }.onFailure {
                        if (fallbackUrl != null) {
                            tabManager.loadInActiveTab(fallbackUrl)
                        } else {
                            Toast.makeText(this, "No app available to open link", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }.getOrDefault(false)
    }

    override fun onPopupBlocked(tab: BrowserTab, uri: String) {
        if (isFinishing || isDestroyed) return
        val cleanUri = uri.trim()
        if (cleanUri.isBlank()) return
        Snackbar.make(binding.rootContainer, "Popup blocked", Snackbar.LENGTH_LONG)
            .setAction("Allow") {
                tabManager.openNewTab(
                    initialUrl = cleanUri,
                    isPrivate = tab.isPrivate,
                    desktopMode = tab.isDesktopMode,
                    select = true,
                    openAdjacent = true
                )
            }
            .show()
    }

    override fun resetSessionPromptState(session: GeckoSession) {
        promptHelper.resetSessionPromptState(session)
    }

    override fun attachPromptDelegate(session: GeckoSession) {
        promptHelper.attachToSession(session)
    }

    override fun attachPermissionDelegate(session: GeckoSession) {
        // Attached together in GeckoPromptHelper.attachToSession
    }

    override fun onSessionCreated(session: GeckoSession) {
        app.extensionManager.bindSessionDelegates(session)
    }

    override fun onSessionClosed(session: GeckoSession) {
        app.extensionManager.unbindSessionDelegates(session)
    }
}
