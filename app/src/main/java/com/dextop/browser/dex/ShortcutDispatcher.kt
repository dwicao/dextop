package com.dextop.browser.dex

import android.view.KeyEvent

enum class BrowserShortcut {
    NEW_TAB,
    NEW_PRIVATE_TAB,
    REOPEN_CLOSED_TAB,
    CLOSE_TAB,
    NEXT_TAB,
    PREV_TAB,
    FOCUS_OMNIBOX,
    RELOAD,
    HARD_RELOAD,
    FIND_IN_PAGE,
    BOOKMARK_PAGE,
    OPEN_HISTORY,
    OPEN_DOWNLOADS,
    TOGGLE_BOOKMARKS_BAR,
    BACK,
    FORWARD,
    ZOOM_IN,
    ZOOM_OUT,
    ZOOM_RESET,
    TOGGLE_FULLSCREEN,
    SEARCH_TABS,
    NEW_WINDOW,
    ESCAPE,
    SWITCH_TAB_1,
    SWITCH_TAB_2,
    SWITCH_TAB_3,
    SWITCH_TAB_4,
    SWITCH_TAB_5,
    SWITCH_TAB_6,
    SWITCH_TAB_7,
    SWITCH_TAB_8,
    SWITCH_TAB_LAST
}

/**
 * Pure desktop keyboard shortcut resolver for Samsung DeX physical keyboards.
 */
object ShortcutDispatcher {

    fun resolve(keyCode: Int, isCtrl: Boolean, isShift: Boolean, isAlt: Boolean): BrowserShortcut? {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && !isCtrl && !isAlt && !isShift) {
            return BrowserShortcut.ESCAPE
        }
        if (keyCode == KeyEvent.KEYCODE_F11 && !isCtrl && !isAlt && !isShift) {
            return BrowserShortcut.TOGGLE_FULLSCREEN
        }
        if (keyCode == KeyEvent.KEYCODE_F5 && !isAlt) {
            return if (isCtrl || isShift) BrowserShortcut.HARD_RELOAD else BrowserShortcut.RELOAD
        }
        if (keyCode == KeyEvent.KEYCODE_F6 && !isCtrl && !isAlt && !isShift) {
            return BrowserShortcut.FOCUS_OMNIBOX
        }

        if (isAlt && !isCtrl && !isShift) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcut.BACK
                KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserShortcut.FORWARD
                KeyEvent.KEYCODE_D -> BrowserShortcut.FOCUS_OMNIBOX
                else -> null
            }
        }

        // Ignore Ctrl+Alt (AltGr on international keyboards) so typing @ / € / brackets is never hijacked.
        if (!isCtrl || isAlt) return null

        return when (keyCode) {
            KeyEvent.KEYCODE_T -> if (isShift) BrowserShortcut.REOPEN_CLOSED_TAB else BrowserShortcut.NEW_TAB
            KeyEvent.KEYCODE_N -> if (isShift) BrowserShortcut.NEW_PRIVATE_TAB else BrowserShortcut.NEW_WINDOW
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_F4 -> if (!isShift) BrowserShortcut.CLOSE_TAB else null
            KeyEvent.KEYCODE_TAB -> if (isShift) BrowserShortcut.PREV_TAB else BrowserShortcut.NEXT_TAB
            KeyEvent.KEYCODE_PAGE_DOWN -> if (!isShift) BrowserShortcut.NEXT_TAB else null
            KeyEvent.KEYCODE_PAGE_UP -> if (!isShift) BrowserShortcut.PREV_TAB else null
            KeyEvent.KEYCODE_L -> if (!isShift) BrowserShortcut.FOCUS_OMNIBOX else null
            KeyEvent.KEYCODE_R -> if (isShift) BrowserShortcut.HARD_RELOAD else BrowserShortcut.RELOAD
            KeyEvent.KEYCODE_F -> if (!isShift) BrowserShortcut.FIND_IN_PAGE else null
            KeyEvent.KEYCODE_D -> if (!isShift) BrowserShortcut.BOOKMARK_PAGE else null
            KeyEvent.KEYCODE_H -> if (!isShift) BrowserShortcut.OPEN_HISTORY else null
            KeyEvent.KEYCODE_J -> if (!isShift) BrowserShortcut.OPEN_DOWNLOADS else null
            KeyEvent.KEYCODE_B -> if (isShift) BrowserShortcut.TOGGLE_BOOKMARKS_BAR else null
            KeyEvent.KEYCODE_A -> if (isShift) BrowserShortcut.SEARCH_TABS else null
            // Note: on many US keyboards '+' is Shift+'=' so allow Shift for ZOOM_IN.
            KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> BrowserShortcut.ZOOM_IN
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> if (!isShift) BrowserShortcut.ZOOM_OUT else null
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> if (!isShift) BrowserShortcut.ZOOM_RESET else null
            KeyEvent.KEYCODE_1 -> if (!isShift) BrowserShortcut.SWITCH_TAB_1 else null
            KeyEvent.KEYCODE_2 -> if (!isShift) BrowserShortcut.SWITCH_TAB_2 else null
            KeyEvent.KEYCODE_3 -> if (!isShift) BrowserShortcut.SWITCH_TAB_3 else null
            KeyEvent.KEYCODE_4 -> if (!isShift) BrowserShortcut.SWITCH_TAB_4 else null
            KeyEvent.KEYCODE_5 -> if (!isShift) BrowserShortcut.SWITCH_TAB_5 else null
            KeyEvent.KEYCODE_6 -> if (!isShift) BrowserShortcut.SWITCH_TAB_6 else null
            KeyEvent.KEYCODE_7 -> if (!isShift) BrowserShortcut.SWITCH_TAB_7 else null
            KeyEvent.KEYCODE_8 -> if (!isShift) BrowserShortcut.SWITCH_TAB_8 else null
            KeyEvent.KEYCODE_9 -> if (!isShift) BrowserShortcut.SWITCH_TAB_LAST else null
            else -> null
        }
    }
}
