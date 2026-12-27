package io.github.daisukikaffuchino.hoshimi.userscript

import android.content.Context
import java.util.concurrent.atomic.AtomicReference

/**
 * Built-in default-disabled UserScripts and offline `hoshimi://` `@require` resolution.
 */
object BuiltInUserScripts {
    const val DEVTOOLS_REQUIRE_URI = "hoshimi://devtools"
    const val ASSET_REQUIRE_PREFIX = "hoshimi://assets/"
    val DEVTOOLS_SCRIPT_ID: String =
        UserScriptHeaderParser.computeScriptId("hoshimi", "网页前端开发调试")

    fun isBuiltIn(scriptId: String): Boolean = scriptId == DEVTOOLS_SCRIPT_ID

    private const val VCONSOLE_ASSET_PATH = "hoshimi/vconsole.min.js"
    private val SAFE_ASSET_NAME_REGEX = Regex("^[a-zA-Z0-9._-]+\\.js$")
    private val cachedDevToolsBundle = AtomicReference<String?>(null)

    val DEVTOOLS_SCRIPT_SOURCE: String = """
        // ==UserScript==
        // @name         网页前端开发调试
        // @namespace    hoshimi
        // @version      1.0
        // @description  内置离线网页前端调试面板（控制台 / 网络 / 元素 / 存储）
        // @author       Hoshimi
        // @match        *://*/*
        // @noframes
        // @grant        none
        // @run-at       document-start
        // @require      hoshimi://devtools
        // ==/UserScript==

        (function () {
          'use strict';
          if (window.HoshimiDevTools && typeof window.HoshimiDevTools.mount === 'function') {
            window.HoshimiDevTools.mount();
          }
        })();
    """.trimIndent()

    fun resolveBuiltInRequire(context: Context, uri: String): String? {
        val clean = uri.trim()
        if (clean == DEVTOOLS_REQUIRE_URI) {
            return cachedDevToolsBundle.get() ?: loadAndWrapDevTools(context).also {
                if (it != null) cachedDevToolsBundle.compareAndSet(null, it)
            }
        }
        if (clean.startsWith(ASSET_REQUIRE_PREFIX)) {
            val fileName = clean.removePrefix(ASSET_REQUIRE_PREFIX)
            if (!SAFE_ASSET_NAME_REGEX.matches(fileName)) return null
            return runCatching {
                context.assets.open("hoshimi/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
        }
        return null
    }

    private fun loadAndWrapDevTools(context: Context): String? {
        val vConsoleSource = runCatching {
            context.assets.open(VCONSOLE_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return null

        // Isolate UMD globals so host-page CommonJS/AMD loaders cannot hijack window.VConsole.
        return buildString(vConsoleSource.length + 2048) {
            append("(function(exports, module, define) {\n")
            append(vConsoleSource)
            append("\n}).call(window, undefined, undefined, undefined);\n")
            append(DEVTOOLS_WRAPPER_JS)
        }
    }

    private val DEVTOOLS_WRAPPER_JS = """
        (function () {
          'use strict';
          if (window.HoshimiDevTools) return;
          var activeInstance = null;
          var mediaQuery = null;
          var mediaListener = null;

          function detectTheme() {
            try {
              if (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) {
                return 'dark';
              }
            } catch (_) {}
            return 'light';
          }

          function bindThemeListener(instance, hasExplicitTheme) {
            if (hasExplicitTheme || !window.matchMedia) return;
            try {
              mediaQuery = window.matchMedia('(prefers-color-scheme: dark)');
              mediaListener = function (e) {
                if (activeInstance && typeof activeInstance.setOption === 'function') {
                  activeInstance.setOption('theme', e && e.matches ? 'dark' : 'light');
                }
              };
              if (typeof mediaQuery.addEventListener === 'function') {
                mediaQuery.addEventListener('change', mediaListener);
              } else if (typeof mediaQuery.addListener === 'function') {
                mediaQuery.addListener(mediaListener);
              }
            } catch (_) {}
          }

          function cleanupThemeListener() {
            if (!mediaQuery || !mediaListener) return;
            try {
              if (typeof mediaQuery.removeEventListener === 'function') {
                mediaQuery.removeEventListener('change', mediaListener);
              } else if (typeof mediaQuery.removeListener === 'function') {
                mediaQuery.removeListener(mediaListener);
              }
            } catch (_) {}
            mediaQuery = null;
            mediaListener = null;
          }

          function mount(options) {
            if (activeInstance) return activeInstance;
            if (typeof window.VConsole !== 'function') return null;
            var opts = Object.assign({}, options || {});
            var hasExplicitTheme = Object.prototype.hasOwnProperty.call(opts, 'theme');
            if (!hasExplicitTheme) {
              opts.theme = detectTheme();
            }
            activeInstance = new window.VConsole(opts);
            bindThemeListener(activeInstance, hasExplicitTheme);
            return activeInstance;
          }

          function destroy() {
            cleanupThemeListener();
            if (activeInstance && typeof activeInstance.destroy === 'function') {
              activeInstance.destroy();
            }
            activeInstance = null;
          }

          window.HoshimiDevTools = {
            mount: mount,
            unmount: destroy,
            destroy: destroy,
            get instance() { return activeInstance; }
          };
        })();
    """.trimIndent()
}
