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
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && !isCtrl && !isAlt) {
            return BrowserShortcut.ESCAPE
        }
        if (keyCode == KeyEvent.KEYCODE_F11 && !isCtrl && !isAlt) {
            return BrowserShortcut.TOGGLE_FULLSCREEN
        }
        if (keyCode == KeyEvent.KEYCODE_F5 && !isAlt) {
            return if (isCtrl || isShift) BrowserShortcut.HARD_RELOAD else BrowserShortcut.RELOAD
        }
        if (keyCode == KeyEvent.KEYCODE_F6 && !isCtrl && !isAlt) {
            return BrowserShortcut.FOCUS_OMNIBOX
        }

        if (isAlt && !isCtrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcut.BACK
                KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserShortcut.FORWARD
                KeyEvent.KEYCODE_D -> BrowserShortcut.FOCUS_OMNIBOX
                else -> null
            }
        }

        if (!isCtrl) return null

        return when (keyCode) {
            KeyEvent.KEYCODE_T -> if (isShift) BrowserShortcut.REOPEN_CLOSED_TAB else BrowserShortcut.NEW_TAB
            KeyEvent.KEYCODE_N -> when {
                isShift -> BrowserShortcut.NEW_PRIVATE_TAB
                else -> BrowserShortcut.NEW_WINDOW
            }
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_F4 -> BrowserShortcut.CLOSE_TAB
            KeyEvent.KEYCODE_TAB -> if (isShift) BrowserShortcut.PREV_TAB else BrowserShortcut.NEXT_TAB
            KeyEvent.KEYCODE_PAGE_DOWN -> BrowserShortcut.NEXT_TAB
            KeyEvent.KEYCODE_PAGE_UP -> BrowserShortcut.PREV_TAB
            KeyEvent.KEYCODE_L -> BrowserShortcut.FOCUS_OMNIBOX
            KeyEvent.KEYCODE_R -> if (isShift) BrowserShortcut.HARD_RELOAD else BrowserShortcut.RELOAD
            KeyEvent.KEYCODE_F -> BrowserShortcut.FIND_IN_PAGE
            KeyEvent.KEYCODE_D -> BrowserShortcut.BOOKMARK_PAGE
            KeyEvent.KEYCODE_H -> BrowserShortcut.OPEN_HISTORY
            KeyEvent.KEYCODE_J -> BrowserShortcut.OPEN_DOWNLOADS
            KeyEvent.KEYCODE_B -> if (isShift) BrowserShortcut.TOGGLE_BOOKMARKS_BAR else null
            KeyEvent.KEYCODE_A -> if (isShift) BrowserShortcut.SEARCH_TABS else null
            KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> BrowserShortcut.ZOOM_IN
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> BrowserShortcut.ZOOM_OUT
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> BrowserShortcut.ZOOM_RESET
            KeyEvent.KEYCODE_1 -> BrowserShortcut.SWITCH_TAB_1
            KeyEvent.KEYCODE_2 -> BrowserShortcut.SWITCH_TAB_2
            KeyEvent.KEYCODE_3 -> BrowserShortcut.SWITCH_TAB_3
            KeyEvent.KEYCODE_4 -> BrowserShortcut.SWITCH_TAB_4
            KeyEvent.KEYCODE_5 -> BrowserShortcut.SWITCH_TAB_5
            KeyEvent.KEYCODE_6 -> BrowserShortcut.SWITCH_TAB_6
            KeyEvent.KEYCODE_7 -> BrowserShortcut.SWITCH_TAB_7
            KeyEvent.KEYCODE_8 -> BrowserShortcut.SWITCH_TAB_8
            KeyEvent.KEYCODE_9 -> BrowserShortcut.SWITCH_TAB_LAST
            else -> null
        }
    }
}
