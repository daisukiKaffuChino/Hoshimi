package io.github.daisukikaffuchino.hoshimi.webview

import io.github.daisukikaffuchino.hoshimi.events.BrowserTransientEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageInjectedScriptsTest {

    @Test
    fun pageHelpersScript_includesClipboardTextareaAndInputFallback() {
        val script = WebPageInjectedScripts.buildPageHelpersScript(
            token = "tok-123",
            nativeInterfaceName = "__hoshimiNative",
            initialClipboardMode = "ask"
        )
        assertTrue(script.contains("_selectedText"))
        assertTrue(script.contains("_captureCopyEventText"))
        assertTrue(script.contains("_handleAskExecCopy"))
        assertTrue(script.contains("TEXTAREA"))
        assertTrue(script.contains("INPUT"))
        assertTrue(script.contains("Document.prototype"))
        assertTrue(script.contains("Clipboard.prototype"))
        assertTrue(script.contains("page.clipboardWrite"))
        // Policy state must live in private closure, never in mutable public Symbol.for keys
        assertFalse(script.contains("hoshimi.clipboard.mode"))
        assertFalse(script.contains("hoshimi.pass.capture"))
        assertTrue(script.contains("if(s!==tok)return;"))
    }

    @Test
    fun updateClipboardModeScript_requiresSecretTokenAndNormalizesMode() {
        val updateJs = WebPageInjectedScripts.buildUpdateClipboardModeScript(
            token = "secret-tok-99",
            mode = "INVALID_MODE"
        )
        assertTrue(updateJs.contains("\"secret-tok-99\""))
        assertTrue(updateJs.contains("\"ask\""))
        assertFalse(updateJs.contains("hoshimi.clipboard.mode"))
    }

    @Test
    fun privacyAndAdvancedScript_returnsNullWhenAllDisabled() {
        val script = WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = false,
            disableWebRtc = false,
            globalPrivacyControl = false,
            forceZoom = false
        )
        assertNull(script)
    }

    @Test
    fun privacyAndAdvancedScript_forceZoomStripsUserScalableAndMaximumScaleForAllFormats() {
        val script = WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = true,
            disableWebRtc = true,
            globalPrivacyControl = true,
            forceZoom = true
        )
        assertNotNull(script)
        val js = script!!
        assertTrue(js.contains("doNotTrack"))
        assertTrue(js.contains("globalPrivacyControl"))
        assertTrue(js.contains("RTCPeerConnection"))
        assertTrue(js.contains("HTMLIFrameElement"))
        assertTrue(js.contains("meta[name=\"viewport\" i]"))
        assertTrue(js.contains("user-scalable"))
        assertTrue(js.contains("maximum-scale"))
        assertTrue(js.contains("DOMContentLoaded"))
    }

    @Test
    fun siteConfigUpdated_supportsNonReloadingUpdates() {
        val reloadDefault = BrowserTransientEvent.SiteConfigUpdated("example.com")
        assertTrue(reloadDefault.requiresReload)

        val liveOnly = BrowserTransientEvent.SiteConfigUpdated("example.com", requiresReload = false)
        assertFalse(liveOnly.requiresReload)
    }
}
