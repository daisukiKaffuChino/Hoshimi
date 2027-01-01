package io.github.daisukikaffuchino.hoshimi.shell

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellKeyboardShortcutsTest {

    @Test
    fun resolvesAllBrowserShortcuts() {
        assertEquals(
            BrowserShortcutAction.NEW_TAB,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_T, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.CLOSE_TAB,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_W, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.FOCUS_ADDRESS_BAR,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_L, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.RELOAD,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_R, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.RELOAD,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_F5, isCtrlPressed = false, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.FIND_IN_PAGE,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_F, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.GO_BACK,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_DPAD_LEFT, isCtrlPressed = false, isAltPressed = true, isShiftPressed = false, isMetaPressed = false)
        )
        assertEquals(
            BrowserShortcutAction.GO_FORWARD,
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_DPAD_RIGHT, isCtrlPressed = false, isAltPressed = true, isShiftPressed = false, isMetaPressed = false)
        )
    }

    @Test
    fun ignoresUnmappedOrExtraModifierCombinations() {
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_T, isCtrlPressed = true, isAltPressed = false, isShiftPressed = true, isMetaPressed = false)
        )
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_T, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = true)
        )
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_C, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_V, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_A, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
        assertNull(
            ShellKeyboardShortcuts.resolve(KeyEvent.KEYCODE_F5, isCtrlPressed = true, isAltPressed = false, isShiftPressed = false, isMetaPressed = false)
        )
    }
}
