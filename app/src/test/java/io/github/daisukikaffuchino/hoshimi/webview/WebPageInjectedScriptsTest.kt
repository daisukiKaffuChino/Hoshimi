package io.github.daisukikaffuchino.hoshimi.webview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageInjectedScriptsTest {

    @Test
    fun desktopViewportScriptRewritesViewportAndSkipsInternalOrigin() {
        val script = WebPageInjectedScripts.buildDesktopViewportScript(1280)
        assertTrue(script.contains("https://appassets.androidplatform.net"))
        assertTrue(script.contains("meta[name=\"viewport\"]"))
        assertTrue(script.contains("Math.max(1280,baseWidth)"))
        assertTrue(script.contains("user-scalable=yes"))
        assertTrue(script.contains("MutationObserver"))
        assertTrue(script.contains("data-hoshimi-desktop"))
    }

    @Test
    fun privacyScriptReturnsNullWhenAllFlagsOffAndPatchesIframesWhenWebRtcDisabled() {
        assertNull(
            WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
                doNotTrack = false,
                disableWebRtc = false,
                globalPrivacyControl = false,
                forceZoom = false
            )
        )

        val script = WebPageInjectedScripts.buildPrivacyAndAdvancedScript(
            doNotTrack = true,
            disableWebRtc = true,
            globalPrivacyControl = true,
            forceZoom = true
        )
        assertNotNull(script)
        assertTrue(script!!.contains("navigator,'doNotTrack'"))
        assertTrue(script.contains("navigator,'globalPrivacyControl'"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("RTCSessionDescription"))
        assertTrue(script.contains("RTCIceCandidate"))
        assertTrue(script.contains("contentWindow"))
        assertTrue(script.contains("contentDocument"))
        assertTrue(script.contains("hoshimi.webrtc.patched"))
        assertTrue(script.contains("maximum-scale=5"))
    }

    @Test
    fun pageHelpersScriptBridgesPrintAndDownloadHintsWithoutGlobalLeak() {
        val token = "0123456789abcdef0123456789abcdef"
        val script = WebPageInjectedScripts.buildPageHelpersScript(token, "__hoshimiNative")

        assertTrue(script.contains("https://appassets.androidplatform.net"))
        assertTrue(script.contains("action:'page.print'"))
        assertTrue(script.contains("action:'page.downloadHint'"))
        assertTrue(script.contains("a[download]"))
        assertTrue(script.contains("HTMLAnchorElement"))
        assertTrue(script.contains("Symbol.for('hoshimi.pagehelpers.installed')"))
        assertFalse(script.contains("window.token"))
    }
}
