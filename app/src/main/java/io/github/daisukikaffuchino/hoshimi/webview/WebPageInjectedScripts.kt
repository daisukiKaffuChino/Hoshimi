package io.github.daisukikaffuchino.hoshimi.webview

import org.json.JSONObject

/**
 * Generates compact, closed-IIFE document-start JavaScript helpers for:
 * - Desktop viewport width rewriting when desktop mode is active.
 * - Privacy & advanced flags including recursive same-origin `iframe` WebRTC blocking.
 * - Scoped `window.print()` bridging and `<a download="filename">` capture.
 */
object WebPageInjectedScripts {
    const val DESKTOP_VIEWPORT_MIN_WIDTH = 1024
    private const val INTERNAL_ORIGIN = "https://appassets.androidplatform.net"

    fun buildDesktopViewportScript(minWidth: Int = DESKTOP_VIEWPORT_MIN_WIDTH): String {
        val safeMinWidth = minWidth.coerceIn(640, 2560)
        return buildString {
            append("(function(){'use strict';")
            append("if(location.origin==='").append(INTERNAL_ORIGIN).append("')return;")
            append("function applyViewport(){")
            append("var head=document.head||document.getElementsByTagName('head')[0];")
            append("if(!head)return false;")
            append("var desktopMeta=null;")
            append("var existing=document.querySelectorAll('meta[name=\"viewport\"]');")
            append("for(var i=0;i<existing.length;i++){")
            append("var el=existing[i];")
            append("if(el.hasAttribute('data-hoshimi-desktop')){desktopMeta=el;}else if(el.parentNode){el.parentNode.removeChild(el);}")
            append("}")
            append("if(!desktopMeta){desktopMeta=document.createElement('meta');desktopMeta.setAttribute('name','viewport');desktopMeta.setAttribute('data-hoshimi-desktop','1');}")
            append("var baseWidth=window.innerWidth||").append(safeMinWidth).append(";")
            append("if(desktopMeta.hasAttribute('data-hoshimi-width')){var prev=parseInt(desktopMeta.getAttribute('data-hoshimi-width'),10);if(prev>0)baseWidth=prev;}else{desktopMeta.setAttribute('data-hoshimi-width',String(baseWidth));}")
            append("desktopMeta.setAttribute('content','width='+Math.max(").append(safeMinWidth).append(",baseWidth)+', user-scalable=yes');")
            append("if(!desktopMeta.parentNode){head.appendChild(desktopMeta);}")
            append("return true;}")
            append("if(!applyViewport()&&document.documentElement){")
            append("var obs=new MutationObserver(function(){if(applyViewport()){obs.disconnect();}});")
            append("obs.observe(document.documentElement,{childList:true,subtree:true});")
            append("}")
            append("window.addEventListener('load',function(){applyViewport();},{once:true});")
            append("})();")
        }
    }

    fun buildPrivacyAndAdvancedScript(
        doNotTrack: Boolean,
        disableWebRtc: Boolean,
        globalPrivacyControl: Boolean,
        forceZoom: Boolean
    ): String? {
        if (!doNotTrack && !disableWebRtc && !globalPrivacyControl && !forceZoom) return null
        return buildString {
            append("(function(){'use strict';")
            append("if(location.origin==='").append(INTERNAL_ORIGIN).append("')return;")
            if (doNotTrack) {
                append("try{Object.defineProperty(navigator,'doNotTrack',{get:function(){return '1';},configurable:true});}catch(_){}")
            }
            if (globalPrivacyControl) {
                append("try{Object.defineProperty(navigator,'globalPrivacyControl',{get:function(){return true;},configurable:true});}catch(_){}")
            }
            if (disableWebRtc) {
                append("var _rk=Symbol.for('hoshimi.webrtc.patched');")
                append("var _rn=['RTCPeerConnection','webkitRTCPeerConnection','mozRTCPeerConnection','msRTCPeerConnection','RTCSessionDescription','webkitRTCSessionDescription','mozRTCSessionDescription','RTCIceCandidate','webkitRTCIceCandidate','mozRTCIceCandidate','RTCDataChannel'];")
                append("function _patchRtc(win){if(!win)return;")
                append("try{if(win[_rk])return;}catch(_){return;}")
                append("try{win[_rk]=true;}catch(_){}")
                append("for(var i=0;i<_rn.length;i++){var k=_rn[i];if(k in win){try{Object.defineProperty(win,k,{value:undefined,configurable:false,writable:false});}catch(_){try{win[k]=undefined;}catch(__){}}}}")
                append("try{var fp=win.HTMLIFrameElement&&win.HTMLIFrameElement.prototype;if(!fp)return;")
                append("var cwDesc=Object.getOwnPropertyDescriptor(fp,'contentWindow');")
                append("if(cwDesc&&cwDesc.configurable&&cwDesc.get&&!cwDesc.get[_rk]){var origCw=cwDesc.get;var wrappedCw=function(){var w=origCw.call(this);if(w){try{_patchRtc(w);}catch(_){}}return w;};wrappedCw[_rk]=true;Object.defineProperty(fp,'contentWindow',{get:wrappedCw,configurable:true,enumerable:cwDesc.enumerable});}")
                append("var cdDesc=Object.getOwnPropertyDescriptor(fp,'contentDocument');")
                append("if(cdDesc&&cdDesc.configurable&&cdDesc.get&&!cdDesc.get[_rk]){var origCd=cdDesc.get;var wrappedCd=function(){var d=origCd.call(this);if(d&&d.defaultView){try{_patchRtc(d.defaultView);}catch(_){}}return d;};wrappedCd[_rk]=true;Object.defineProperty(fp,'contentDocument',{get:wrappedCd,configurable:true,enumerable:cdDesc.enumerable});}")
                append("}catch(_){}}")
                append("_patchRtc(window);")
            }
            if (forceZoom) {
                append("function _hz(){var m=document.querySelector('meta[name=\"viewport\"]');if(m){var c=(m.getAttribute('content')||'').replace(/user-scalable\\s*=\\s*no/gi,'user-scalable=yes').replace(/maximum-scale\\s*=\\s*[0-9.]+/gi,'maximum-scale=5');if(!/user-scalable/i.test(c))c+=(c?', ':'')+'user-scalable=yes';m.setAttribute('content',c);}}")
                append("if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',_hz,{once:true});}else{_hz();}")
            }
            append("})();")
        }
    }

    fun buildPageHelpersScript(token: String, nativeInterfaceName: String): String {
        val tokenJson = JSONObject.quote(token)
        val ifaceJson = JSONObject.quote(nativeInterfaceName)
        return buildString {
            append("(function(){'use strict';")
            append("if(location.origin==='").append(INTERNAL_ORIGIN).append("')return;")
            append("var guardKey=Symbol.for('hoshimi.pagehelpers.installed');")
            append("if(window[guardKey])return;")
            append("var bridge=window[").append(ifaceJson).append("];")
            append("if(!bridge||typeof bridge.send!=='function')return;")
            append("try{Object.defineProperty(window,guardKey,{value:true,enumerable:false,configurable:false,writable:false});}catch(_){window[guardKey]=true;}")
            append("var tok=").append(tokenJson).append(";")
            // 1. Bridge window.print() to native print / PDF flow
            append("try{if(typeof window.print==='function'){var _origPrint=window.print;window.print=function(){try{bridge.send(tok,JSON.stringify({id:'',action:'page.print',params:{}}));}catch(_){try{_origPrint.call(window);}catch(__){}}};}}catch(_){}")
            // 2. Capture <a download="name"> hints before native DownloadListener fires
            append("function _reportAnchor(a){if(!a||typeof a.getAttribute!=='function')return;var name=a.getAttribute('download');if(!name)return;name=String(name).trim();if(!name||name==='undefined'||name==='null')return;var href=a.href||'';if(!href||href.length>1048576)return;try{bridge.send(tok,JSON.stringify({id:'',action:'page.downloadHint',params:{url:href,name:name}}));}catch(_){}}")
            append("document.addEventListener('click',function(ev){var t=ev&&ev.target;if(!t||typeof t.closest!=='function')return;var a=t.closest('a[download]');if(a)_reportAnchor(a);},true);")
            append("try{var ap=window.HTMLAnchorElement&&window.HTMLAnchorElement.prototype;if(ap&&typeof ap.click==='function'){var _origClick=ap.click;ap.click=function(){try{_reportAnchor(this);}catch(_){}return _origClick.apply(this,arguments);};}}catch(_){}")
            append("})();")
        }
    }
}
