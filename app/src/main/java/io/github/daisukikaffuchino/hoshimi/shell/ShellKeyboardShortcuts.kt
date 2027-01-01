package io.github.daisukikaffuchino.hoshimi.shell

import android.view.KeyEvent

enum class BrowserShortcutAction {
    NEW_TAB,
    CLOSE_TAB,
    FOCUS_ADDRESS_BAR,
    RELOAD,
    FIND_IN_PAGE,
    GO_BACK,
    GO_FORWARD
}

/**
 * Pure key-combination resolver for external hardware keyboards.
 */
object ShellKeyboardShortcuts {

    fun resolve(
        keyCode: Int,
        isCtrlPressed: Boolean,
        isAltPressed: Boolean,
        isShiftPressed: Boolean,
        isMetaPressed: Boolean
    ): BrowserShortcutAction? {
        if (isMetaPressed) return null
        if (isCtrlPressed && !isAltPressed && !isShiftPressed) {
            return when (keyCode) {
                KeyEvent.KEYCODE_T -> BrowserShortcutAction.NEW_TAB
                KeyEvent.KEYCODE_W -> BrowserShortcutAction.CLOSE_TAB
                KeyEvent.KEYCODE_L -> BrowserShortcutAction.FOCUS_ADDRESS_BAR
                KeyEvent.KEYCODE_R -> BrowserShortcutAction.RELOAD
                KeyEvent.KEYCODE_F -> BrowserShortcutAction.FIND_IN_PAGE
                else -> null
            }
        }
        if (isAltPressed && !isCtrlPressed && !isShiftPressed) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> BrowserShortcutAction.GO_BACK
                KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserShortcutAction.GO_FORWARD
                else -> null
            }
        }
        if (!isCtrlPressed && !isAltPressed && !isShiftPressed && keyCode == KeyEvent.KEYCODE_F5) {
            return BrowserShortcutAction.RELOAD
        }
        return null
    }
}
