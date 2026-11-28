package com.dextop.browser.dex

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.InputDevice

enum class DesktopModePreference {
    AUTO_DEX,
    ALWAYS_DESKTOP,
    MOBILE
}

data class DexState(
    val isSamsungDex: Boolean,
    val isDeskUiMode: Boolean,
    val hasExternalDisplay: Boolean,
    val hasHardwareKeyboardOrMouse: Boolean,
    val isWideViewport: Boolean,
    val effectiveDesktopLayout: Boolean,
    val effectiveDesktopUserAgent: Boolean
)

/**
 * Detects Samsung DeX and desktop-class environments (external monitor, freeform/wide screen,
 * hardware mouse/keyboard) without requiring proprietary Samsung SDK AARs.
 */
object DexEnvironment {

    private const val WIDE_VIEWPORT_DP = 720
    private const val SEM_DESKTOP_MODE_ENABLED_VALUE = 1

    fun inspect(
        context: Context,
        config: Configuration = context.resources.configuration,
        preference: DesktopModePreference = DesktopModePreference.AUTO_DEX
    ): DexState {
        val samsungDex = isSamsungDesktopModeEnabled(config)
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val deskUiMode =
            (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_DESK ||
                uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_DESK

        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val hasExternalDisplay = displayManager?.displays?.any { display ->
            display.displayId != Display.DEFAULT_DISPLAY &&
                display.state != Display.STATE_OFF &&
                (display.flags and Display.FLAG_PRIVATE) == 0
        } == true

        val hasHardwareInput = hasMouseOrKeyboardAttached()
        val isWide = config.screenWidthDp >= WIDE_VIEWPORT_DP

        val isDesktopEnv = samsungDex || deskUiMode || hasExternalDisplay || (isWide && hasHardwareInput)

        val effectiveLayout = when (preference) {
            DesktopModePreference.ALWAYS_DESKTOP -> true
            DesktopModePreference.MOBILE -> false
            DesktopModePreference.AUTO_DEX -> isDesktopEnv || isWide
        }

        val effectiveDesktopUa = when (preference) {
            DesktopModePreference.ALWAYS_DESKTOP -> true
            DesktopModePreference.MOBILE -> false
            DesktopModePreference.AUTO_DEX -> isDesktopEnv || isWide
        }

        return DexState(
            isSamsungDex = samsungDex,
            isDeskUiMode = deskUiMode,
            hasExternalDisplay = hasExternalDisplay,
            hasHardwareKeyboardOrMouse = hasHardwareInput,
            isWideViewport = isWide,
            effectiveDesktopLayout = effectiveLayout,
            effectiveDesktopUserAgent = effectiveDesktopUa
        )
    }

    private fun isSamsungDesktopModeEnabled(config: Configuration): Boolean {
        return runCatching {
            val field = config.javaClass.getField("semDesktopModeEnabled")
            val enabledVal = runCatching {
                config.javaClass.getField("SEM_DESKTOP_MODE_ENABLED").getInt(null)
            }.getOrDefault(SEM_DESKTOP_MODE_ENABLED_VALUE)
            field.getInt(config) == enabledVal
        }.getOrDefault(false)
    }

    private fun hasMouseOrKeyboardAttached(): Boolean {
        return runCatching {
            InputDevice.getDeviceIds().any { id ->
                val device = InputDevice.getDevice(id) ?: return@any false
                if (device.isVirtual) return@any false
                val sources = device.sources
                val hasMouse = (sources and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
                val hasTrackpad = (sources and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
                val hasAlphaKeyboard =
                    (sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
                        device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
                hasMouse || hasTrackpad || hasAlphaKeyboard
            }
        }.getOrDefault(false)
    }
}
