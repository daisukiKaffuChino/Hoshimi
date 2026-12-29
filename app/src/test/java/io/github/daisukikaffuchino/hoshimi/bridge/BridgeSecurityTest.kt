package io.github.daisukikaffuchino.hoshimi.bridge

import io.github.daisukikaffuchino.hoshimi.internal.InternalPageRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeSecurityTest {

    @Test
    fun issuesUnique128BitTokensAndEnforcesPermissionAndOrigin() {
        val registry = BridgeTokenRegistry()
        val grant1 = registry.issueToken(
            tabId = "tab-1",
            origin = InternalPageRoutes.INTERNAL_ORIGIN,
            grantMask = BridgePermissions.SEARCH_SUGGEST or BridgePermissions.SNAPSHOT_READ
        )
        val grant2 = registry.issueToken(
            tabId = "tab-1",
            origin = InternalPageRoutes.INTERNAL_ORIGIN,
            grantMask = BridgePermissions.INTERNAL_PAGE_ALL
        )

        assertEquals(32, grant1.token.length)
        assertTrue(grant1.token.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(grant1.token, grant2.token)
        assertNotEquals(grant1.dispatchKey, grant2.dispatchKey)

        // Valid origin + granted permission succeeds
        assertNotNull(
            registry.validate(
                grant1.token,
                BridgePermissions.SEARCH_SUGGEST,
                InternalPageRoutes.INTERNAL_ORIGIN
            )
        )

        // Missing permission fails
        assertNull(
            registry.validate(
                grant1.token,
                BridgePermissions.INTERNAL_NAVIGATE,
                InternalPageRoutes.INTERNAL_ORIGIN
            )
        )
        assertNull(
            registry.validate(
                grant1.token,
                BridgePermissions.BOOKMARKS_WRITE,
                InternalPageRoutes.INTERNAL_ORIGIN
            )
        )
        assertNotNull(
            registry.validate(
                grant2.token,
                BridgePermissions.BOOKMARKS_WRITE,
                InternalPageRoutes.INTERNAL_ORIGIN
            )
        )

        // Mismatched origin (e.g. third-party site or iframe) fails
        assertNull(
            registry.validate(
                grant1.token,
                BridgePermissions.SEARCH_SUGGEST,
                "https://evil.example.com"
            )
        )

        // Forged / malformed token fails
        assertNull(registry.validate("forged", BridgePermissions.SEARCH_SUGGEST))
        assertNull(registry.validate("0".repeat(32), BridgePermissions.SEARCH_SUGGEST))

        // Revoking tab immediately invalidates all tokens for that tab
        registry.revokeForTab("tab-1")
        assertEquals(0, registry.activeTokenCount())
        assertNull(registry.validate(grant2.token, BridgePermissions.INTERNAL_NAVIGATE))
    }

    @Test
    fun bootstrapScriptIsolatesTokenAndCallbacksInClosureAndSymbol() {
        val token = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val dispatchKey = "hoshimi.cb.00112233445566778899aabbccddeeff"
        val script = BridgeBootstrapScript.build(token, dispatchKey)

        assertTrue(script.contains("const callbacks = new Map();"))
        assertTrue(script.contains("Symbol.for(\"hoshimi.internal.bridge.v1\")"))
        assertTrue(script.contains("Symbol.for(hDispatchName)"))
        assertTrue(script.contains("Object.prototype.hasOwnProperty.call(window, bridgeSym)"))
        assertTrue(script.contains("hoshimi:bridge-ready"))
        assertTrue(script.contains("Object.freeze("))
        assertFalse("Must not attach plain window.callbacks global", script.contains("window.callbacks"))
        assertFalse("Must not expose token on window", script.contains("window.token"))

        val invocation = BridgeBootstrapScript.buildCallbackInvocationJs(
            dispatchKey = dispatchKey,
            callbackId = "7",
            ok = true,
            dataJsonLiteral = "{\"items\":[]}"
        )
        assertTrue(invocation.contains("window[Symbol.for(\"$dispatchKey\")]"))
        assertTrue(invocation.contains("fn(\"7\",true,{\"items\":[]})"))
    }

    @Test
    fun memoryStoreUpdatesAtomicallyForLockFreeSyncReads() {
        val store = BridgeMemoryStore(BridgeMemorySnapshot(appVersion = "1.0"))
        store.update {
            it.copy(
                engineHost = "duckduckgo.com",
                bookmarks = listOf(BookmarkSnapshotItem("1", "Kotlin", "https://kotlinlang.org"))
            )
        }
        val snap = store.get()
        assertEquals("1.0", snap.appVersion)
        assertEquals("duckduckgo.com", snap.engineHost)
        assertEquals(1, snap.bookmarks.size)
        assertEquals("Kotlin", snap.bookmarks.first().title)
    }

    @Test
    fun validatesBackgroundTabAgainstItsOwnOriginAndFailsClosedWhenMissing() {
        val registry = BridgeTokenRegistry()
        val bgGrant = registry.issueToken(
            tabId = "tab-bg",
            origin = "https://download.example.com",
            grantMask = BridgePermissions.BLOB_DOWNLOAD
        )
        val scopedGrant = registry.issueToken(
            tabId = "tab-gm",
            origin = BridgeTokenRegistry.ORIGIN_PREDICATE_SCOPED,
            grantMask = BridgePermissions.INTERNAL_NAVIGATE,
            originPredicate = { it.endsWith(".example.org") }
        )

        val origins = mapOf(
            "tab-fg" to "https://news.other.net",
            "tab-bg" to "https://download.example.com",
            "tab-gm" to "https://sub.example.org"
        )

        // Background tab stays valid even when foreground tab is on a completely different origin
        assertNotNull(
            registry.validate(
                token = bgGrant.token,
                requiredPermission = BridgePermissions.BLOB_DOWNLOAD,
                originForTabProvider = { tabId -> origins[tabId] }
            )
        )
        assertNotNull(
            registry.validate(
                token = scopedGrant.token,
                requiredPermission = BridgePermissions.INTERNAL_NAVIGATE,
                originForTabProvider = { tabId -> origins[tabId] }
            )
        )

        // Fail-closed when tab origin is missing (e.g. closed or frozen tab)
        assertNull(
            registry.validate(
                token = bgGrant.token,
                requiredPermission = BridgePermissions.BLOB_DOWNLOAD,
                originForTabProvider = { null }
            )
        )
        assertNull(
            registry.validate(
                token = scopedGrant.token,
                requiredPermission = BridgePermissions.INTERNAL_NAVIGATE,
                originForTabProvider = { null }
            )
        )
    }

    @Test
    fun pageHelpersPermissionIsScopedToExternalSitesAndExcludedFromInternalMask() {
        assertFalse((BridgePermissions.INTERNAL_PAGE_ALL and BridgePermissions.PAGE_HELPERS) != 0L)

        val registry = BridgeTokenRegistry()
        val helperGrant = registry.issueToken(
            tabId = "tab-ext",
            origin = BridgeTokenRegistry.ORIGIN_PREDICATE_SCOPED,
            grantMask = BridgePermissions.PAGE_HELPERS,
            originPredicate = { it.startsWith("http://") || it.startsWith("https://") }
        )

        assertNotNull(
            registry.validate(
                token = helperGrant.token,
                requiredPermission = BridgePermissions.PAGE_HELPERS,
                originForTabProvider = { "https://example.com" }
            )
        )
        assertNull(
            registry.validate(
                token = helperGrant.token,
                requiredPermission = BridgePermissions.INTERNAL_NAVIGATE,
                originForTabProvider = { "https://example.com" }
            )
        )
        assertNull(
            registry.validate(
                token = helperGrant.token,
                requiredPermission = BridgePermissions.PAGE_HELPERS,
                originForTabProvider = { InternalPageRoutes.INTERNAL_ORIGIN }
            )
        )
    }
}
