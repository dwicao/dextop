package com.dextop.browser.ui

import android.widget.Toast
import com.dextop.browser.DextopApp
import com.dextop.browser.dex.DesktopModePreference
import com.dextop.browser.tabs.TabManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.mozilla.geckoview.GeckoSession

/**
 * DeX & viewport-mode dialog controller for Dextop.
 *
 * Owns the DeX mode picker dialog and the toolbar desktop-site toggle.
 * Reads live desktop state through [effectiveDesktopModeProvider] and applies
 * preference changes through [refreshDexEnvironment], both owned by the host
 * activity.
 */
class DexUiController(
    private val activity: BrowserActivity,
    private val app: DextopApp,
    private val tabManager: TabManager,
    private val effectiveDesktopModeProvider: () -> Boolean,
    private val refreshDexEnvironment: () -> Unit
) {

    fun showDexModeDialog() {
        val options = arrayOf(
            "Auto (Desktop on Samsung DeX / wide displays)",
            "Always Desktop (Default)",
            "Mobile"
        )
        val currentIdx = app.repository.desktopModePreference.ordinal
        MaterialAlertDialogBuilder(activity)
            .setTitle("DeX & Viewport Mode")
            .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                app.repository.desktopModePreference = DesktopModePreference.entries[which]
                refreshDexEnvironment()
                tabManager.applyPreferenceDesktopModeToAllTabs(effectiveDesktopModeProvider())
                tabManager.activeTab()?.session?.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun toggleDesktopModeFromUi() {
        val enabled = tabManager.toggleDesktopModeForActiveTab() ?: return
        if (enabled &&
            app.repository.desktopModePreference == DesktopModePreference.AUTO_DEX &&
            !effectiveDesktopModeProvider()
        ) {
            app.repository.desktopModePreference = DesktopModePreference.ALWAYS_DESKTOP
            refreshDexEnvironment()
        }
        Toast.makeText(
            activity,
            if (enabled) "Desktop site enabled" else "Mobile site enabled",
            Toast.LENGTH_SHORT
        ).show()
    }
}
