package com.dextop.browser.extensions

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.crash.CrashLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class RecommendedAddon(
    val title: String,
    val slug: String,
    val summary: String
)

/**
 * Coordinates user-installed Firefox WebExtensions (.xpi / addons.mozilla.org),
 * permission prompts, extension actions/popups, and runtime lifecycle delegates.
 */
class ExtensionManager(context: Context) {

    interface UiHost {
        fun showExtensionInstallPrompt(
            extension: WebExtension,
            permissions: Array<out String>,
            origins: Array<out String>,
            dataCollectionPermissions: Array<out String>,
            result: GeckoResult<WebExtension.PermissionPromptResponse>
        )

        fun showExtensionPermissionPrompt(
            title: String,
            extension: WebExtension,
            permissions: Array<out String>,
            origins: Array<out String>,
            result: GeckoResult<AllowOrDeny>
        )

        fun openExtensionTab(url: String?, select: Boolean, openSession: Boolean = false): GeckoSession
        fun openExtensionPopupSession(extension: WebExtension, session: GeckoSession)
        fun notifyExtensionEvent(message: String)
    }

    companion object {
        val RECOMMENDED_ADDONS = listOf(
            RecommendedAddon("Dark Reader", "darkreader", "Dark mode for every website"),
            RecommendedAddon("uBlock Origin", "ublock-origin", "Wide-spectrum content blocker"),
            RecommendedAddon("Bitwarden", "bitwarden-password-manager", "Open-source password manager"),
            RecommendedAddon("Enhancer for YouTube", "enhancer-for-youtube", "Extra player controls & tweaks"),
            RecommendedAddon("Stylus", "styl-us", "Custom CSS themes for websites"),
            RecommendedAddon("Violentmonkey", "violentmonkey", "Open-source userscript manager")
        )

        fun isXpiDownload(url: String, mimeType: String?): Boolean {
            val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
            return cleanPath.endsWith(".xpi") ||
                mimeType.equals("application/x-xpinstall", ignoreCase = true)
        }
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var runtime: GeckoRuntime? = null
    private var uiHost: UiHost? = null
    private var lastProcessRespawnAt = 0L

    private val _extensions = MutableStateFlow<List<WebExtension>>(emptyList())
    val extensions: StateFlow<List<WebExtension>> = _extensions.asStateFlow()

    private val _actions = MutableStateFlow<Map<String, WebExtension.Action>>(emptyMap())
    val actions: StateFlow<Map<String, WebExtension.Action>> = _actions.asStateFlow()

    fun setUiHost(host: UiHost?) {
        uiHost = host
    }

    fun attach(geckoRuntime: GeckoRuntime) {
        runtime = geckoRuntime
        val controller = geckoRuntime.webExtensionController

        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val res = GeckoResult<WebExtension.PermissionPromptResponse>()
                val host = uiHost
                if (host == null) {
                    res.complete(
                        WebExtension.PermissionPromptResponse(false, false, false)
                    )
                    return res
                }
                host.showExtensionInstallPrompt(
                    extension = extension,
                    permissions = permissions,
                    origins = origins,
                    dataCollectionPermissions = dataCollectionPermissions,
                    result = res
                )
                return res
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>,
                newDataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                val res = GeckoResult<AllowOrDeny>()
                val host = uiHost
                if (host == null) {
                    res.complete(AllowOrDeny.DENY)
                    return res
                }
                host.showExtensionPermissionPrompt(
                    title = "Update Permissions",
                    extension = extension,
                    permissions = newPermissions,
                    origins = newOrigins,
                    result = res
                )
                return res
            }

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                val res = GeckoResult<AllowOrDeny>()
                val host = uiHost
                if (host == null) {
                    res.complete(AllowOrDeny.DENY)
                    return res
                }
                host.showExtensionPermissionPrompt(
                    title = "Additional Permissions",
                    extension = extension,
                    permissions = permissions,
                    origins = origins,
                    result = res
                )
                return res
            }
        })

        controller.setAddonManagerDelegate(object : WebExtensionController.AddonManagerDelegate {
            override fun onInstalled(extension: WebExtension) {
                bindDelegates(extension)
                refreshExtensions()
            }

            override fun onUninstalled(extension: WebExtension) {
                _actions.value = _actions.value - extension.id
                refreshExtensions()
            }

            override fun onEnabled(extension: WebExtension) {
                bindDelegates(extension)
                refreshExtensions()
            }

            override fun onDisabled(extension: WebExtension) {
                refreshExtensions()
            }

            override fun onReady(extension: WebExtension) {
                bindDelegates(extension)
                refreshExtensions()
            }

            override fun onOptionalPermissionsChanged(extension: WebExtension) {
                refreshExtensions()
            }

            override fun onInstallationFailed(
                extension: WebExtension?,
                installException: WebExtension.InstallException
            ) {
                CrashLogger.logNonFatal(
                    appContext,
                    "WebExtensionInstallFailed",
                    installException,
                    "ext=${extension?.id}, code=${installException.code}"
                )
                uiHost?.notifyExtensionEvent("Extension install failed (code ${installException.code})")
            }
        })

        controller.setDebuggerDelegate(object : WebExtensionController.DebuggerDelegate {
            override fun onExtensionListUpdated() {
                refreshExtensions()
            }
        })

        controller.setExtensionProcessDelegate(object : WebExtensionController.ExtensionProcessDelegate {
            override fun onDisabledProcessSpawning() {
                CrashLogger.logNonFatal(
                    appContext,
                    "ExtensionProcess",
                    null,
                    "Remote extension process spawning disabled"
                )
                val now = System.currentTimeMillis()
                if (now - lastProcessRespawnAt > 15_000L) {
                    lastProcessRespawnAt = now
                    controller.enableExtensionProcessSpawning()
                }
            }
        })

        refreshExtensions()
    }

    fun refreshExtensions() {
        val controller = runtime?.webExtensionController ?: return
        mainHandler.post {
            controller.list().accept(
                { list ->
                    val userExtensions = list.orEmpty()
                        .filterNot { it.isBuiltIn || it.id == AdblockManager.EXTENSION_ID }
                        .sortedBy { (it.metaData?.name ?: it.id).lowercase() }
                    userExtensions.forEach { bindDelegates(it) }
                    _extensions.value = userExtensions
                },
                { err ->
                    CrashLogger.logNonFatal(appContext, "ExtensionList", err)
                }
            )
        }
    }

    private fun bindDelegates(extension: WebExtension) {
        if (extension.isBuiltIn || extension.id == AdblockManager.EXTENSION_ID) return

        extension.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(
                source: WebExtension,
                createDetails: WebExtension.CreateTabDetails
            ): GeckoResult<GeckoSession>? {
                val host = uiHost ?: return null
                // WebExtensionController.newTab requires an unopened GeckoSession and loads the URI itself.
                val session = host.openExtensionTab(
                    url = createDetails.url,
                    select = createDetails.active != false,
                    openSession = false
                )
                return GeckoResult.fromValue(session)
            }

            override fun onOpenOptionsPage(source: WebExtension) {
                openOptionsPage(source)
            }
        })

        extension.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                if (session == null) {
                    _actions.value = _actions.value + (extension.id to action)
                }
            }

            override fun onPageAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                if (session == null) {
                    _actions.value = _actions.value + (extension.id to action)
                }
            }

            override fun onTogglePopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? = openPopupForExtension(extension)

            override fun onOpenPopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? = openPopupForExtension(extension)
        })
    }

    private fun openPopupForExtension(extension: WebExtension): GeckoResult<GeckoSession>? {
        val rt = runtime ?: return null
        val host = uiHost ?: return null
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .allowJavascript(true)
            .build()
        val popupSession = GeckoSession(settings)
        popupSession.open(rt)
        host.openExtensionPopupSession(extension, popupSession)
        return GeckoResult.fromValue(popupSession)
    }

    fun installFromUri(
        uriString: String,
        fromFile: Boolean = false,
        onComplete: (Result<WebExtension>) -> Unit = {}
    ) {
        val controller = runtime?.webExtensionController ?: run {
            onComplete(Result.failure(IllegalStateException("Runtime unavailable")))
            return
        }
        val method = if (fromFile) {
            WebExtensionController.INSTALLATION_METHOD_FROM_FILE
        } else {
            WebExtensionController.INSTALLATION_METHOD_MANAGER
        }
        mainHandler.post {
            controller.install(uriString, method).accept(
                { ext ->
                    if (ext != null) {
                        bindDelegates(ext)
                        refreshExtensions()
                        onComplete(Result.success(ext))
                    } else {
                        onComplete(Result.failure(IllegalStateException("Install returned null")))
                    }
                },
                { err ->
                    onComplete(Result.failure(err ?: RuntimeException("Install failed")))
                }
            )
        }
    }

    suspend fun installFromContentUri(
        contentUri: Uri,
        onComplete: (Result<WebExtension>) -> Unit
    ) {
        val localUri = withContext(Dispatchers.IO) {
            val cacheDir = File(appContext.cacheDir, "extensions").apply { mkdirs() }
            val tempXpi = File(cacheDir, "addon-${System.currentTimeMillis()}.xpi")
            appContext.contentResolver.openInputStream(contentUri)?.use { input ->
                FileOutputStream(tempXpi).use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("Cannot open selected file")
            Uri.fromFile(tempXpi).toString()
        }
        installFromUri(localUri, fromFile = true, onComplete = onComplete)
    }

    suspend fun resolveAmoXpiUrl(slugOrUrl: String): String? = withContext(Dispatchers.IO) {
        val trimmed = slugOrUrl.trim()
        if (trimmed.isEmpty()) return@withContext null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            if (trimmed.substringBefore('?').endsWith(".xpi", ignoreCase = true)) {
                return@withContext trimmed
            }
            val amoSlug = Regex("addons\\.mozilla\\.org/(?:[^/]+/)?firefox/addon/([^/?#]+)")
                .find(trimmed)?.groupValues?.getOrNull(1)
            if (amoSlug.isNullOrBlank()) return@withContext trimmed
            return@withContext fetchAmoLatestXpiUrl(amoSlug)
        }
        fetchAmoLatestXpiUrl(trimmed)
    }

    private fun fetchAmoLatestXpiUrl(slug: String): String? {
        var conn: HttpURLConnection? = null
        return runCatching {
            val api = URL("https://addons.mozilla.org/api/v5/addons/addon/$slug/")
            conn = (api.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
            }
            if (conn!!.responseCode !in 200..299) return@runCatching null
            val json = JSONObject(conn!!.inputStream.bufferedReader().use { it.readText() })
            json.optJSONObject("current_version")
                ?.optJSONObject("file")
                ?.optString("url")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull().also {
            runCatching { conn?.disconnect() }
        }
    }

    fun setEnabled(extension: WebExtension, enabled: Boolean, onDone: (Boolean) -> Unit = {}) {
        val controller = runtime?.webExtensionController ?: return
        mainHandler.post {
            val op = if (enabled) {
                controller.enable(extension, WebExtensionController.EnableSource.USER)
            } else {
                controller.disable(extension, WebExtensionController.EnableSource.USER)
            }
            op.accept(
                { updated ->
                    refreshExtensions()
                    onDone(updated != null)
                },
                { err ->
                    CrashLogger.logNonFatal(appContext, "ExtensionToggle", err)
                    onDone(false)
                }
            )
        }
    }

    fun setAllowedInPrivate(
        extension: WebExtension,
        allowed: Boolean,
        onDone: (Boolean) -> Unit = {}
    ) {
        val controller = runtime?.webExtensionController ?: return
        mainHandler.post {
            controller.setAllowedInPrivateBrowsing(extension, allowed).accept(
                { updated ->
                    refreshExtensions()
                    onDone(updated != null)
                },
                { err ->
                    CrashLogger.logNonFatal(appContext, "ExtensionPrivateToggle", err)
                    onDone(false)
                }
            )
        }
    }

    fun uninstall(extension: WebExtension, onDone: (Boolean) -> Unit = {}) {
        val controller = runtime?.webExtensionController ?: return
        mainHandler.post {
            controller.uninstall(extension).accept(
                {
                    _actions.value = _actions.value - extension.id
                    refreshExtensions()
                    onDone(true)
                },
                { err ->
                    CrashLogger.logNonFatal(appContext, "ExtensionUninstall", err)
                    onDone(false)
                }
            )
        }
    }

    fun triggerActionOrOptions(extension: WebExtension) {
        val action = _actions.value[extension.id]
        if (action != null) {
            action.click()
            return
        }
        if (!openOptionsPage(extension)) {
            uiHost?.notifyExtensionEvent("This extension runs automatically in the background.")
        }
    }

    fun openOptionsPage(extension: WebExtension): Boolean {
        val optionsUrl = extension.metaData?.optionsPageUrl?.takeIf { it.isNotBlank() } ?: return false
        val host = uiHost ?: return false
        host.openExtensionTab(url = optionsUrl, select = true, openSession = true)
        return true
    }
}
