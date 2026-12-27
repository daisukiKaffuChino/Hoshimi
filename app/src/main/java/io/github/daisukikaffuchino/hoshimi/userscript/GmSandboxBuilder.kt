package io.github.daisukikaffuchino.hoshimi.userscript

import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
import io.github.daisukikaffuchino.hoshimi.bridge.BridgeGrant

/**
 * Wraps a [LoadedUserScript] in a strictly closure-isolated IIFE providing the full `GM_*` and
 * `GM.*` sandbox APIs.
 *
 * Security guarantees:
 * - The 128-bit [BridgeGrant.token] and all async callback maps (`xhrCallbacks`, `menuCallbacks`)
 *   live strictly inside the IIFE closure and are NEVER attached to named `window` properties.
 * - Native async callbacks (`GM_xmlhttpRequest` events, `GM_registerMenuCommand` clicks) enter
 *   exclusively through a per-script random non-enumerable `Symbol.for(dispatchKey)` channel.
 * - Top-frame guard (`window.top === window.self`) prevents untrusted third-party iframes from
 *   executing top-level userscripts or reading the sandbox token.
 */
object GmSandboxBuilder {
    const val NATIVE_GM_INTERFACE_NAME = "__hoshimiGmNative"

    fun buildWrappedScript(
        script: LoadedUserScript,
        grant: BridgeGrant,
        appVersion: String,
        urlGuardJs: String? = null
    ): String {
        val qToken = BridgeBootstrapScript.quoteJs(grant.token)
        val qDispatch = BridgeBootstrapScript.quoteJs(grant.dispatchKey)
        val qScriptId = BridgeBootstrapScript.quoteJs(script.entity.scriptId)
        val qScriptName = BridgeBootstrapScript.quoteJs(script.entity.name)
        val qScriptVersion = BridgeBootstrapScript.quoteJs(script.entity.version ?: "1.0.0")
        val qAppVersion = BridgeBootstrapScript.quoteJs(appVersion)
        val qRunAt = BridgeBootstrapScript.quoteJs(ScriptRunAt.label(script.entity.runAt))
        val topFrameOnly = ((script.entity.flags and UserScriptManager.FLAG_NO_FRAMES) != 0).toString()
        val urlGuardLine = if (!urlGuardJs.isNullOrBlank()) {
            "if (location.origin === 'https://appassets.androidplatform.net' || !($urlGuardJs)) { return; }"
        } else {
            ""
        }

        val requiredBlock = if (script.requiredSources.isEmpty()) {
            ""
        } else {
            script.requiredSources.joinToString("\n;\n") + "\n;\n"
        }

        return """
            (function(hToken, hDispatchName) {
              'use strict';
              if ($topFrameOnly && window.top !== window.self) {
                return;
              }
              $urlGuardLine
              const nativeGm = window.$NATIVE_GM_INTERFACE_NAME;
              if (!nativeGm || typeof nativeGm.call !== 'function' || typeof nativeGm.send !== 'function') {
                return;
              }

              const xhrCallbacks = new Map();
              const menuCallbacks = new Map();
              let nextXhrId = 1;
              let nextMenuId = 1;

              const dispatchSym = Symbol.for(hDispatchName);
              Object.defineProperty(window, dispatchSym, {
                value: function(kind, id, payload) {
                  if (kind === 'xhr') {
                    const cbs = xhrCallbacks.get(id);
                    if (!cbs) return;
                    const evType = payload && payload.event;
                    const resp = payload && payload.response || {};
                    if (evType === 'readystatechange' && typeof cbs.onreadystatechange === 'function') {
                      cbs.onreadystatechange(resp);
                    } else if (evType === 'progress' && typeof cbs.onprogress === 'function') {
                      cbs.onprogress(resp);
                    } else if (evType === 'load') {
                      if (cbs.responseType === 'arraybuffer' && typeof resp.responseBase64 === 'string') {
                        const bin = atob(resp.responseBase64);
                        const bytes = new Uint8Array(bin.length);
                        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                        resp.response = bytes.buffer;
                        delete resp.responseBase64;
                      } else if (cbs.responseType === 'blob' && typeof resp.responseBase64 === 'string') {
                        const bin = atob(resp.responseBase64);
                        const bytes = new Uint8Array(bin.length);
                        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                        resp.response = new Blob([bytes], { type: resp.responseMimeType || 'application/octet-stream' });
                        delete resp.responseBase64;
                      } else if (cbs.responseType === 'json' && typeof resp.responseText === 'string') {
                        try { resp.response = JSON.parse(resp.responseText); } catch (_) { resp.response = null; }
                      }
                      if (typeof cbs.onreadystatechange === 'function') cbs.onreadystatechange(resp);
                      if (typeof cbs.onload === 'function') cbs.onload(resp);
                      if (typeof cbs.onloadend === 'function') cbs.onloadend(resp);
                      xhrCallbacks.delete(id);
                    } else if (evType === 'error') {
                      if (typeof cbs.onerror === 'function') cbs.onerror(resp);
                      if (typeof cbs.onloadend === 'function') cbs.onloadend(resp);
                      xhrCallbacks.delete(id);
                    } else if (evType === 'timeout') {
                      if (typeof cbs.ontimeout === 'function') cbs.ontimeout(resp);
                      if (typeof cbs.onloadend === 'function') cbs.onloadend(resp);
                      xhrCallbacks.delete(id);
                    }
                  } else if (kind === 'menu') {
                    const fn = menuCallbacks.get(id);
                    if (typeof fn === 'function') {
                      try { fn(); } catch (err) { console.error('[Hoshimi GM_menu]', err); }
                    }
                  }
                },
                configurable: false,
                enumerable: false,
                writable: false
              });

              function gmCall(action, params) {
                const raw = nativeGm.call(hToken, JSON.stringify({ action: action, params: params || {} }));
                if (!raw) return null;
                try { return JSON.parse(raw); } catch (_) { return null; }
              }

              function gmSend(action, params) {
                nativeGm.send(hToken, JSON.stringify({ action: action, params: params || {} }));
              }

              function decodeStored(rawJson, defaultValue) {
                if (rawJson === null || rawJson === undefined) return defaultValue;
                try { return JSON.parse(rawJson); } catch (_) { return rawJson; }
              }

              function GM_getValue(key, defaultValue) {
                const res = gmCall('getValue', { key: String(key) });
                if (!res || !res.found) return defaultValue;
                return decodeStored(res.value, defaultValue);
              }

              function GM_setValue(key, value) {
                gmSend('setValue', { key: String(key), value: JSON.stringify(value === undefined ? null : value) });
              }

              function GM_deleteValue(key) {
                gmSend('deleteValue', { key: String(key) });
              }

              function GM_listValues() {
                const res = gmCall('listValues', {});
                return (res && Array.isArray(res.keys)) ? res.keys : [];
              }

              function GM_getValues(keysOrDefaults) {
                const out = {};
                if (Array.isArray(keysOrDefaults)) {
                  const res = gmCall('getValues', { keys: keysOrDefaults.map(String) });
                  const map = (res && res.values) || {};
                  keysOrDefaults.forEach(function(k) {
                    const sk = String(k);
                    if (Object.prototype.hasOwnProperty.call(map, sk)) {
                      out[sk] = decodeStored(map[sk], undefined);
                    }
                  });
                } else if (keysOrDefaults && typeof keysOrDefaults === 'object') {
                  const keys = Object.keys(keysOrDefaults);
                  const res = gmCall('getValues', { keys: keys });
                  const map = (res && res.values) || {};
                  keys.forEach(function(k) {
                    out[k] = Object.prototype.hasOwnProperty.call(map, k)
                      ? decodeStored(map[k], keysOrDefaults[k])
                      : keysOrDefaults[k];
                  });
                }
                return out;
              }

              function GM_setValues(valuesObj) {
                if (!valuesObj || typeof valuesObj !== 'object') return;
                const serialized = {};
                Object.keys(valuesObj).forEach(function(k) {
                  serialized[k] = JSON.stringify(valuesObj[k] === undefined ? null : valuesObj[k]);
                });
                gmSend('setValues', { values: serialized });
              }

              function GM_deleteValues(keys) {
                if (!Array.isArray(keys)) return;
                gmSend('deleteValues', { keys: keys.map(String) });
              }

              function GM_addStyle(cssText) {
                const style = document.createElement('style');
                style.textContent = String(cssText || '');
                const mount = function() {
                  (document.head || document.documentElement).appendChild(style);
                };
                if (document.head || document.documentElement) {
                  mount();
                } else {
                  document.addEventListener('DOMContentLoaded', mount, { once: true });
                }
                return style;
              }

              function GM_addElement(parentOrTag, tagOrAttrs, maybeAttrs) {
                let parent = document.head || document.documentElement;
                let tagName;
                let attrs;
                if (typeof parentOrTag === 'string') {
                  tagName = parentOrTag;
                  attrs = tagOrAttrs || {};
                } else {
                  if (parentOrTag && parentOrTag.appendChild) parent = parentOrTag;
                  tagName = String(tagOrAttrs || 'div');
                  attrs = maybeAttrs || {};
                }
                const el = document.createElement(tagName);
                Object.keys(attrs).forEach(function(k) {
                  if (k === 'textContent') {
                    el.textContent = String(attrs[k]);
                  } else {
                    el.setAttribute(k, String(attrs[k]));
                  }
                });
                if (parent) parent.appendChild(el);
                return el;
              }

              function GM_xmlhttpRequest(details) {
                if (!details || !details.url) return { abort: function() {} };
                const id = 'xhr_' + (nextXhrId++);
                const respType = String(details.responseType || 'text').toLowerCase();
                xhrCallbacks.set(id, {
                  responseType: respType,
                  onload: details.onload,
                  onerror: details.onerror,
                  onprogress: details.onprogress,
                  onreadystatechange: details.onreadystatechange,
                  ontimeout: details.ontimeout,
                  onloadend: details.onloadend
                });
                gmSend('xmlhttpRequest', {
                  requestId: id,
                  method: String(details.method || 'GET').toUpperCase(),
                  url: String(details.url),
                  headers: details.headers || {},
                  data: details.data !== undefined && details.data !== null ? String(details.data) : null,
                  timeout: Number(details.timeout || 15000),
                  responseType: respType,
                  anonymous: Boolean(details.anonymous),
                  overrideMimeType: details.overrideMimeType ? String(details.overrideMimeType) : null
                });
                return {
                  abort: function() {
                    xhrCallbacks.delete(id);
                    gmSend('xmlhttpRequestAbort', { requestId: id });
                  }
                };
              }

              function GM_download(detailsOrUrl, maybeName) {
                const payload = typeof detailsOrUrl === 'string'
                  ? { url: detailsOrUrl, name: maybeName || '' }
                  : {
                      url: String((detailsOrUrl && detailsOrUrl.url) || ''),
                      name: String((detailsOrUrl && detailsOrUrl.name) || ''),
                      headers: (detailsOrUrl && detailsOrUrl.headers) || {}
                    };
                if (payload.url) {
                  gmSend('download', payload);
                }
              }

              function GM_openInTab(url, optionsOrBg) {
                if (!url) return null;
                const active = typeof optionsOrBg === 'boolean'
                  ? !optionsOrBg
                  : !(optionsOrBg && optionsOrBg.active === false);
                gmSend('openInTab', { url: String(url), active: active });
                return { closed: false, close: function() {} };
              }

              function GM_setClipboard(data) {
                gmSend('setClipboard', { text: String(data || '') });
              }

              function GM_notification(detailsOrText, title) {
                const text = typeof detailsOrText === 'string'
                  ? detailsOrText
                  : String((detailsOrText && detailsOrText.text) || '');
                const finalTitle = typeof detailsOrText === 'string'
                  ? String(title || $qScriptName)
                  : String((detailsOrText && detailsOrText.title) || $qScriptName);
                gmSend('notification', { title: finalTitle, text: text });
              }

              function GM_registerMenuCommand(caption, callback) {
                const id = $qScriptId + '_menu_' + (nextMenuId++);
                menuCallbacks.set(id, callback);
                gmSend('registerMenuCommand', { commandId: id, caption: String(caption || 'Command') });
                return id;
              }

              function GM_unregisterMenuCommand(commandId) {
                const id = String(commandId || '');
                menuCallbacks.delete(id);
                gmSend('unregisterMenuCommand', { commandId: id });
              }

              function GM_getResourceText(name) {
                const res = gmCall('getResourceText', { name: String(name || '') });
                return (res && typeof res.text === 'string') ? res.text : '';
              }

              function GM_getResourceURL(name) {
                const res = gmCall('getResourceURL', { name: String(name || '') });
                return (res && typeof res.url === 'string') ? res.url : '';
              }

              function GM_log() {
                console.log.apply(console, ['[UserScript:' + $qScriptName + ']'].concat(Array.prototype.slice.call(arguments)));
              }

              const GM_info = Object.freeze({
                scriptHandler: 'Hoshimi',
                version: $qAppVersion,
                script: Object.freeze({
                  id: $qScriptId,
                  name: $qScriptName,
                  version: $qScriptVersion,
                  'run-at': $qRunAt
                })
              });

              const GM = Object.freeze({
                info: GM_info,
                getValue: function(k, d) { return Promise.resolve(GM_getValue(k, d)); },
                setValue: function(k, v) { GM_setValue(k, v); return Promise.resolve(); },
                deleteValue: function(k) { GM_deleteValue(k); return Promise.resolve(); },
                listValues: function() { return Promise.resolve(GM_listValues()); },
                getValues: function(k) { return Promise.resolve(GM_getValues(k)); },
                setValues: function(v) { GM_setValues(v); return Promise.resolve(); },
                deleteValues: function(k) { GM_deleteValues(k); return Promise.resolve(); },
                addStyle: GM_addStyle,
                addElement: GM_addElement,
                xmlHttpRequest: GM_xmlhttpRequest,
                download: GM_download,
                openInTab: GM_openInTab,
                setClipboard: GM_setClipboard,
                notification: GM_notification,
                registerMenuCommand: GM_registerMenuCommand,
                unregisterMenuCommand: GM_unregisterMenuCommand,
                getResourceText: function(n) { return Promise.resolve(GM_getResourceText(n)); },
                getResourceUrl: function(n) { return Promise.resolve(GM_getResourceURL(n)); }
              });

              const unsafeWindow = window;

              try {
                $requiredBlock
                ${script.sourceCode}
              } catch (err) {
                console.error('[Hoshimi UserScript Error:' + $qScriptName + ']', err);
              }
            })($qToken, $qDispatch);
        """.trimIndent()
    }

    fun buildDispatchJs(dispatchKey: String, kind: String, id: String, payloadJsonLiteral: String): String {
        val qDispatch = BridgeBootstrapScript.quoteJs(dispatchKey)
        val qKind = BridgeBootstrapScript.quoteJs(kind)
        val qId = BridgeBootstrapScript.quoteJs(id)
        return "(function(){var fn=window[Symbol.for($qDispatch)];if(typeof fn==='function'){fn($qKind,$qId,$payloadJsonLiteral);}})();"
    }
}
