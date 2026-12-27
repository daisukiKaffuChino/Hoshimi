package io.github.daisukikaffuchino.hoshimi.bridge

/**
 * Generates the closure-isolated bootstrap script injected at document-start ONLY for the
 * trusted internal origin (`https://appassets.androidplatform.net`).
 *
 * Security properties:
 * - The 128-bit token and async callback `Map` remain strictly inside the IIFE closure.
 * - No callback table or token is attached to named `window` properties.
 * - Native async responses invoke a per-session random `Symbol.for(dispatchKey)` function.
 * - Idempotent: safe to invoke again on `onPageCommitVisible` (dispatches `hoshimi:bridge-ready`).
 */
object BridgeBootstrapScript {
    const val NATIVE_INTERFACE_NAME = "__hoshimiNative"
    const val BRIDGE_SYMBOL_NAME = "hoshimi.internal.bridge.v1"
    const val BRIDGE_READY_EVENT = "hoshimi:bridge-ready"
    const val BOOKMARKS_UPDATED_EVENT = "hoshimi:bookmarks-updated"

    fun build(token: String, dispatchKey: String): String {
        val qToken = quoteJs(token)
        val qDispatchKey = quoteJs(dispatchKey)
        val qBridgeSym = quoteJs(BRIDGE_SYMBOL_NAME)
        val qReadyEvent = quoteJs(BRIDGE_READY_EVENT)

        return """
            (function(hToken, hDispatchName) {
              'use strict';
              const bridgeSym = Symbol.for($qBridgeSym);
              const dispatchSym = Symbol.for(hDispatchName);

              if (!Object.prototype.hasOwnProperty.call(window, bridgeSym)) {
                const callbacks = new Map();
                let nextCallbackId = 1;

                function getNative() {
                  return window.$NATIVE_INTERFACE_NAME || null;
                }

                if (!Object.prototype.hasOwnProperty.call(window, dispatchSym)) {
                  Object.defineProperty(window, dispatchSym, {
                    value: function(callbackId, ok, data) {
                      const entry = callbacks.get(callbackId);
                      if (!entry) return;
                      callbacks.delete(callbackId);
                      if (ok) {
                        entry.resolve(data);
                      } else {
                        entry.reject(new Error(typeof data === 'string' ? data : 'Bridge error'));
                      }
                    },
                    configurable: false,
                    enumerable: false,
                    writable: false
                  });
                }

                const api = Object.freeze({
                  send: function(action, params) {
                    return new Promise(function(resolve, reject) {
                      const nativeBridge = getNative();
                      if (!nativeBridge || typeof nativeBridge.send !== 'function') {
                        reject(new Error('Native bridge unavailable'));
                        return;
                      }
                      const id = String(nextCallbackId++);
                      callbacks.set(id, { resolve: resolve, reject: reject });
                      try {
                        nativeBridge.send(
                          hToken,
                          JSON.stringify({ id: id, action: String(action || ''), params: params || {} })
                        );
                      } catch (err) {
                        callbacks.delete(id);
                        reject(err);
                      }
                    });
                  },
                  callSync: function(action, params) {
                    const nativeBridge = getNative();
                    if (!nativeBridge || typeof nativeBridge.call !== 'function') {
                      return null;
                    }
                    const raw = nativeBridge.call(
                      hToken,
                      JSON.stringify({ action: String(action || ''), params: params || {} })
                    );
                    if (!raw) return null;
                    try {
                      return JSON.parse(raw);
                    } catch (_) {
                      return null;
                    }
                  }
                });

                Object.defineProperty(window, bridgeSym, {
                  value: api,
                  configurable: false,
                  enumerable: false,
                  writable: false
                });
              }

              try {
                window.dispatchEvent(new CustomEvent($qReadyEvent));
              } catch (_) {}
            })($qToken, $qDispatchKey);
        """.trimIndent()
    }

    fun buildBookmarksUpdatedEventJs(): String {
        val qEvent = quoteJs(BOOKMARKS_UPDATED_EVENT)
        return "(function(){try{window.dispatchEvent(new CustomEvent($qEvent));}catch(_){}})();"
    }

    fun buildCallbackInvocationJs(
        dispatchKey: String,
        callbackId: String,
        ok: Boolean,
        dataJsonLiteral: String
    ): String {
        val qDispatch = quoteJs(dispatchKey)
        val qId = quoteJs(callbackId)
        val okLiteral = if (ok) "true" else "false"
        return "(function(){var fn=window[Symbol.for($qDispatch)];if(typeof fn==='function'){fn($qId,$okLiteral,$dataJsonLiteral);}})();"
    }

    fun quoteJs(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
