package io.github.daisukikaffuchino.hoshimi.userscript

import io.github.daisukikaffuchino.hoshimi.bridge.BridgeTokenRegistry
import io.github.daisukikaffuchino.hoshimi.data.db.entity.UserScriptEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptEngineTest {

    @Test
    fun parsesUserScriptMetadataAndGrantBitmask() {
        val source = """
            // ==UserScript==
            // @name         Hoshimi Enhancer
            // @namespace    https://hoshimi.example/scripts
            // @version      2.1.0
            // @description  Enhances pages with GM APIs
            // @match        https://*.example.com/*
            // @exclude-match https://admin.example.com/*
            // @run-at       document-start
            // @grant        GM_getValue
            // @grant        GM_setValue
            // @grant        GM_xmlhttpRequest
            // @grant        GM_registerMenuCommand
            // @grant        GM_download
            // @require      https://cdn.example.com/lib.js
            // @resource     customCss https://cdn.example.com/style.css
            // @noframes
            // ==/UserScript==
            console.log('ready');
        """.trimIndent()

        assertTrue(UserScriptHeaderParser.isUserScriptUrl("https://greasyfork.org/scripts/123/code/test.user.js?v=1"))
        assertFalse(UserScriptHeaderParser.isUserScriptUrl("https://example.com/app.js"))

        val parsed = UserScriptHeaderParser.parse(source)
        assertNotNull(parsed)
        parsed!!
        assertEquals("Hoshimi Enhancer", parsed.name)
        assertEquals("2.1.0", parsed.version)
        assertEquals(ScriptRunAt.DOCUMENT_START, parsed.runAt)
        assertTrue(parsed.noFrames)
        assertEquals(listOf("https://*.example.com/*"), parsed.matches)
        assertEquals(listOf("https://admin.example.com/*"), parsed.excludeMatches)
        assertEquals(listOf("https://cdn.example.com/lib.js"), parsed.requires)
        assertEquals("https://cdn.example.com/style.css", parsed.resources["customCss"])

        assertTrue((parsed.grantMask and GmGrantFlags.GET_VALUE) != 0L)
        assertTrue((parsed.grantMask and GmGrantFlags.SET_VALUE) != 0L)
        assertTrue((parsed.grantMask and GmGrantFlags.XML_HTTP_REQUEST) != 0L)
        assertTrue((parsed.grantMask and GmGrantFlags.REGISTER_MENU_COMMAND) != 0L)
        assertTrue((parsed.grantMask and GmGrantFlags.DOWNLOAD) != 0L)
        assertEquals(0L, parsed.grantMask and GmGrantFlags.SET_CLIPBOARD)

        // @grant none strips privileged APIs
        val noneGrant = GmGrantFlags.parseGrants(listOf("none"))
        assertEquals(0L, noneGrant and GmGrantFlags.XML_HTTP_REQUEST)
        assertEquals(0L, noneGrant and GmGrantFlags.SET_VALUE)
    }

    @Test
    fun matchesUrlsAcrossMatchExcludeMatchIncludeAndRegex() {
        assertTrue(
            UserScriptUrlMatcher.matchesScript(
                url = "https://sub.example.com/articles/42",
                matches = listOf("https://*.example.com/*"),
                excludeMatches = listOf("https://admin.example.com/*"),
                includes = emptyList(),
                excludes = emptyList()
            )
        )
        assertFalse(
            UserScriptUrlMatcher.matchesScript(
                url = "https://admin.example.com/panel",
                matches = listOf("https://*.example.com/*"),
                excludeMatches = listOf("https://admin.example.com/*"),
                includes = emptyList(),
                excludes = emptyList()
            )
        )
        assertTrue(
            UserScriptUrlMatcher.matchesScript(
                url = "https://docs.kotlinlang.org/guide",
                matches = emptyList(),
                excludeMatches = emptyList(),
                includes = listOf("/kotlinlang\\.org\\/guide/"),
                excludes = emptyList()
            )
        )
        assertFalse(
            UserScriptUrlMatcher.matchesScript(
                url = "hoshimi://home",
                matches = listOf("<all_urls>"),
                excludeMatches = emptyList(),
                includes = emptyList(),
                excludes = emptyList()
            )
        )
    }

    @Test
    fun sandboxWrapsAllGmApisInClosureWithSymbolDispatchAndIframeGuard() {
        val registry = BridgeTokenRegistry()
        val grant = registry.issueToken(
            tabId = "tab-1",
            origin = "https://example.com",
            grantMask = GmGrantFlags.ALL_STANDARD,
            scriptId = "us_test"
        )
        val loaded = LoadedUserScript(
            entity = UserScriptEntity(
                scriptId = "us_test",
                name = "Demo Script",
                version = "1.0.0",
                contentPath = "/tmp/us_test.user.js",
                runAt = ScriptRunAt.DOCUMENT_START,
                grant = GmGrantFlags.ALL_STANDARD
            ),
            sourceCode = "GM_setValue('k', 1);",
            matches = listOf("https://example.com/*"),
            excludeMatches = emptyList(),
            includes = emptyList(),
            excludes = emptyList(),
            requires = emptyList(),
            resources = emptyMap(),
            requiredSources = emptyList(),
            resourceTexts = emptyMap(),
            resourceDataUrls = emptyMap()
        )

        val wrapped = GmSandboxBuilder.buildWrappedScript(loaded, grant, appVersion = "1.0")
        assertTrue(wrapped.contains("window.top !== window.self"))
        assertTrue(wrapped.contains("const xhrCallbacks = new Map();"))
        assertTrue(wrapped.contains("const menuCallbacks = new Map();"))
        assertTrue(wrapped.contains("Symbol.for(hDispatchName)"))
        assertFalse("Must not attach callback map on window", wrapped.contains("window.xhrCallbacks"))
        assertFalse("Must not expose token on window", wrapped.contains("window.hToken"))

        val requiredApis = listOf(
            "function GM_getValue(",
            "function GM_setValue(",
            "function GM_deleteValue(",
            "function GM_listValues(",
            "function GM_getValues(",
            "function GM_setValues(",
            "function GM_deleteValues(",
            "function GM_addStyle(",
            "function GM_addElement(",
            "function GM_xmlhttpRequest(",
            "function GM_download(",
            "function GM_openInTab(",
            "function GM_setClipboard(",
            "function GM_notification(",
            "function GM_registerMenuCommand(",
            "function GM_unregisterMenuCommand(",
            "function GM_getResourceText(",
            "function GM_getResourceURL(",
            "const GM_info =",
            "function GM_log("
        )
        requiredApis.forEach { api ->
            assertTrue("Missing API in sandbox: $api", wrapped.contains(api))
        }

        // Cross-origin iframe / forged token rejected natively
        assertNotNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://example.com"))
        assertNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://thirdparty.evil"))
        assertNull(registry.validate("0".repeat(32), GmGrantFlags.XML_HTTP_REQUEST, "https://example.com"))
    }

    @Test
    fun honorsNoFramesFlagTldMatchingOriginRulesAndPredicateTokens() {
        val registry = BridgeTokenRegistry()
        val grant = registry.issueToken(
            tabId = "tab-2",
            origin = BridgeTokenRegistry.ORIGIN_PREDICATE_SCOPED,
            grantMask = GmGrantFlags.ALL_STANDARD,
            scriptId = "us_frames",
            originPredicate = { origin ->
                CompiledUserScriptRules(
                    matches = listOf("https://*.example.com/*"),
                    excludeMatches = emptyList(),
                    includes = emptyList(),
                    excludes = emptyList()
                ).matchesOrigin(origin)
            }
        )

        val defaultScript = LoadedUserScript(
            entity = UserScriptEntity(
                scriptId = "us_frames",
                name = "Frames Allowed",
                version = "1.0.0",
                contentPath = "/tmp/us_frames.user.js",
                runAt = ScriptRunAt.DOCUMENT_START,
                flags = 0,
                grant = GmGrantFlags.ALL_STANDARD
            ),
            sourceCode = "void 0;",
            matches = listOf("https://*.example.com/*"),
            excludeMatches = emptyList(),
            includes = emptyList(),
            excludes = emptyList(),
            requires = emptyList(),
            resources = emptyMap(),
            requiredSources = emptyList(),
            resourceTexts = emptyMap(),
            resourceDataUrls = emptyMap()
        )
        val noFramesScript = defaultScript.copy(
            entity = defaultScript.entity.copy(flags = UserScriptManager.FLAG_NO_FRAMES)
        )

        val wrappedAllowFrames = GmSandboxBuilder.buildWrappedScript(
            defaultScript,
            grant,
            appVersion = "1.0",
            urlGuardJs = UserScriptUrlMatcher.buildJsUrlCondition(
                defaultScript.matches,
                defaultScript.excludeMatches,
                defaultScript.includes,
                defaultScript.excludes
            )
        )
        val wrappedNoFrames = GmSandboxBuilder.buildWrappedScript(noFramesScript, grant, appVersion = "1.0")

        assertTrue(wrappedAllowFrames.contains("if (false && window.top !== window.self)"))
        assertTrue(wrappedAllowFrames.contains("location.origin === 'https://appassets.androidplatform.net'"))
        assertTrue(wrappedAllowFrames.contains("anonymous: Boolean(details.anonymous)"))
        assertTrue(wrappedAllowFrames.contains("overrideMimeType"))
        assertTrue(wrappedAllowFrames.contains("cbs.responseType === 'arraybuffer'"))
        assertTrue(wrappedAllowFrames.contains("cbs.responseType === 'blob'"))
        assertTrue(wrappedAllowFrames.contains("cbs.responseType === 'json'"))
        assertTrue(wrappedNoFrames.contains("if (true && window.top !== window.self)"))

        // .tld support
        assertTrue(UserScriptUrlMatcher.matchesIncludeRule("https://www.google.tld/*", "https://www.google.com/search?q=1"))
        assertTrue(UserScriptUrlMatcher.matchesIncludeRule("https://www.google.tld/*", "https://www.google.co.jp/"))
        assertFalse(UserScriptUrlMatcher.matchesIncludeRule("https://www.google.tld/*", "https://www.evil.com/"))

        // Origin rules generation for addDocumentStartJavaScript
        assertEquals(
            setOf("https://example.com", "https://*.example.com"),
            UserScriptUrlMatcher.toWebViewOriginRules(listOf("https://*.example.com/*"), emptyList())
        )
        assertEquals(
            setOf("*"),
            UserScriptUrlMatcher.toWebViewOriginRules(listOf("*://*/*"), emptyList())
        )

        // Predicate-scoped token validates matching origins and strictly rejects internal/evil origins
        assertNotNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://sub.example.com"))
        assertNotNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://example.com"))
        assertNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://evil.org"))
        assertNull(registry.validate(grant.token, GmGrantFlags.XML_HTTP_REQUEST, "https://appassets.androidplatform.net"))
    }

    @Test
    fun builtInDevToolsScriptMetadataAndMatchingAreValid() {
        val parsed = UserScriptHeaderParser.parse(BuiltInUserScripts.DEVTOOLS_SCRIPT_SOURCE)
        assertNotNull(parsed)
        parsed!!
        assertEquals("网页前端开发调试", parsed.name)
        assertEquals(ScriptRunAt.DOCUMENT_START, parsed.runAt)
        assertTrue(parsed.noFrames)
        assertEquals(listOf(BuiltInUserScripts.DEVTOOLS_REQUIRE_URI), parsed.requires)
        val rules = CompiledUserScriptRules(
            matches = parsed.matches,
            excludeMatches = parsed.excludeMatches,
            includes = parsed.includes,
            excludes = parsed.excludes
        )
        assertTrue(rules.matchesUrl("http://localhost:3000/"))
        assertTrue(rules.matchesUrl("https://example.com/app"))
        assertEquals(BuiltInUserScripts.DEVTOOLS_SCRIPT_ID, parsed.scriptId)
        assertTrue(BuiltInUserScripts.isBuiltIn(parsed.scriptId))
        assertFalse(BuiltInUserScripts.isBuiltIn("us_custom_user_script"))
    }

    @Test
    fun userScriptOverridesEmptyAndMalformedHandling() {
        assertTrue(UserScriptOverrides().isEmpty())
        assertNull(UserScriptOverrides().toJson())
        assertTrue(UserScriptOverrides.fromJson(null).isEmpty())
        assertTrue(UserScriptOverrides.fromJson("").isEmpty())
        assertTrue(UserScriptOverrides.fromJson("invalid-json").isEmpty())
        val populated = UserScriptOverrides(
            runAtOverride = ScriptRunAt.DOCUMENT_IDLE,
            matchesOverride = listOf("https://example.com/*"),
            excludesOverride = listOf("https://example.com/admin/*")
        )
        assertFalse(populated.isEmpty())
    }
}
