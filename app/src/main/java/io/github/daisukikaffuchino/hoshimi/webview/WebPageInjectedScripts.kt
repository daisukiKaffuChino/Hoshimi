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
                append("function _hz(){var ms=document.querySelectorAll('meta[name=\"viewport\" i]');if(!ms.length)return false;for(var i=0;i<ms.length;i++){var m=ms[i],raw=m.getAttribute('content')||'',parts=raw.split(/[,;]/),kept=[];for(var j=0;j<parts.length;j++){var p=parts[j].trim();if(!p)continue;var pl=p.toLowerCase();if(/^(?:user-scalable|maximum-scale)(?:\\s*=|$)/.test(pl))continue;kept.push(p);}m.setAttribute('content',kept.join(', '));}return true;}")
                append("if(!_hz()&&document.readyState==='loading'){document.addEventListener('DOMContentLoaded',_hz,{once:true});}")
            }
            append("})();")
        }
    }

    fun buildPageHelpersScript(
        token: String,
        nativeInterfaceName: String,
        initialClipboardMode: String = "allow",
        initialPasswordCaptureEnabled: Boolean = true
    ): String {
        val tokenJson = JSONObject.quote(token)
        val ifaceJson = JSONObject.quote(nativeInterfaceName)
        val normalizedMode = when (initialClipboardMode.lowercase()) {
            "allow", "block", "ask" -> initialClipboardMode.lowercase()
            else -> "ask"
        }
        val modeJson = JSONObject.quote(normalizedMode)
        val passFlag = if (initialPasswordCaptureEnabled) "true" else "false"
        return buildString {
            append("(function(){'use strict';")
            append("if(location.origin==='").append(INTERNAL_ORIGIN).append("')return;")
            append("var tok=").append(tokenJson).append(";")
            append("var initMode=").append(modeJson).append(";")
            append("var initPass=").append(passFlag).append(";")
            append("var cfgKey=Symbol.for('hoshimi.pagehelpers.cfg');")
            append("if(typeof window[cfgKey]==='function'){try{window[cfgKey](tok,initMode,initPass);}catch(_){}return;}")
            append("var guardKey=Symbol.for('hoshimi.pagehelpers.installed');")
            append("if(window[guardKey])return;")
            append("var bridge=window[").append(ifaceJson).append("];")
            append("if(!bridge||typeof bridge.send!=='function')return;")
            append("var _clipModeVal=initMode;")
            append("var _passCapVal=initPass;")
            append("function _applyCfg(s,m,p){if(s!==tok)return;if(m==='allow'||m==='block'||m==='ask')_clipModeVal=m;if(typeof p==='boolean')_passCapVal=p;}")
            append("try{Object.defineProperty(window,cfgKey,{value:_applyCfg,enumerable:false,configurable:false,writable:false});}catch(_){}")
            append("try{Object.defineProperty(window,guardKey,{value:true,enumerable:false,configurable:false,writable:false});}catch(_){window[guardKey]=true;}")
            // 1. Bridge window.print() to native print / PDF flow
            append("try{if(typeof window.print==='function'){var _origPrint=window.print;window.print=function(){try{bridge.send(tok,JSON.stringify({id:'',action:'page.print',params:{}}));}catch(_){try{_origPrint.call(window);}catch(__){}}};}}catch(_){}")
            // 2. Capture <a download="name"> hints before native DownloadListener fires
            append("function _reportAnchor(a){if(!a||typeof a.getAttribute!=='function')return;var name=a.getAttribute('download');if(!name)return;name=String(name).trim();if(!name||name==='undefined'||name==='null')return;var href=a.href||'';if(!href||href.length>1048576)return;try{bridge.send(tok,JSON.stringify({id:'',action:'page.downloadHint',params:{url:href,name:name}}));}catch(_){}}")
            append("document.addEventListener('click',function(ev){var t=ev&&ev.target;if(!t||typeof t.closest!=='function')return;var a=t.closest('a[download]');if(a)_reportAnchor(a);},true);")
            append("try{var ap=window.HTMLAnchorElement&&window.HTMLAnchorElement.prototype;if(ap&&typeof ap.click==='function'){var _origClick=ap.click;ap.click=function(){try{_reportAnchor(this);}catch(_){}return _origClick.apply(this,arguments);};}}catch(_){}")
            // 3. Enforce per-site clipboard write policy (allow / ask / block) through private closure state
            append("var MAX_CLIP=65536;")
            append("function _clipMode(){return(_clipModeVal==='allow'||_clipModeVal==='block'||_clipModeVal==='ask')?_clipModeVal:'ask';}")
            append("function _sendClip(text){if(typeof text!=='string'||!text)return;var clipped=text.length>MAX_CLIP?text.slice(0,MAX_CLIP):text;try{bridge.send(tok,JSON.stringify({id:'',action:'page.clipboardWrite',params:{text:clipped}}));}catch(_){}}")
            append("try{var clipProto=window.Clipboard&&window.Clipboard.prototype;if(clipProto&&typeof clipProto.writeText==='function'){var _origWriteTextP=clipProto.writeText;clipProto.writeText=function(text){var m=_clipMode();if(m==='allow')return _origWriteTextP.apply(this,arguments);if(m==='block')return Promise.reject(new DOMException('Clipboard write blocked','NotAllowedError'));_sendClip(String(text==null?'':text));return Promise.resolve();};}else{var clip=navigator.clipboard;if(clip&&typeof clip.writeText==='function'){var _origWriteText=clip.writeText.bind(clip);clip.writeText=function(text){var m=_clipMode();if(m==='allow')return _origWriteText(text);if(m==='block')return Promise.reject(new DOMException('Clipboard write blocked','NotAllowedError'));_sendClip(String(text==null?'':text));return Promise.resolve();};}}}catch(_){}")
            append("function _selectedText(){try{var s=String(window.getSelection?window.getSelection():'');if(s)return s;}catch(_){}try{var el=document.activeElement;if(el&&(el.tagName==='TEXTAREA'||el.tagName==='INPUT')){var v=String(el.value||'');var st=el.selectionStart;var en=el.selectionEnd;if(typeof st==='number'&&typeof en==='number'&&en>st)return v.slice(st,en);return v;}}catch(_){}return '';}")
            append("var _inCopyCap=false;")
            append("function _captureCopyEventText(){if(_inCopyCap)return '';_inCopyCap=true;try{if(typeof DataTransfer==='function'&&typeof ClipboardEvent==='function'){var dt=new DataTransfer();var cev=new ClipboardEvent('copy',{clipboardData:dt,bubbles:true,cancelable:true});(document.activeElement||document).dispatchEvent(cev);return dt.getData('text/plain')||'';}}catch(_){}finally{_inCopyCap=false;}return '';}")
            append("function _handleAskExecCopy(){var sel=_selectedText()||_captureCopyEventText();if(sel){_sendClip(sel);return true;}return false;}")
            append("try{var docProto=window.Document&&window.Document.prototype;if(docProto&&typeof docProto.execCommand==='function'){var _origExecP=docProto.execCommand;docProto.execCommand=function(cmd,showUi,val){if(String(cmd||'').toLowerCase()==='copy'){var m=_clipMode();if(m==='allow')return _origExecP.apply(this,arguments);if(m==='block')return false;return _handleAskExecCopy();}return _origExecP.apply(this,arguments);};}else if(typeof document.execCommand==='function'){var _origExec=document.execCommand.bind(document);document.execCommand=function(cmd,showUi,val){if(String(cmd||'').toLowerCase()==='copy'){var m=_clipMode();if(m==='allow')return _origExec(cmd,showUi,val);if(m==='block')return false;return _handleAskExecCopy();}return _origExec(cmd,showUi,val);};}}catch(_){}")
            // 4. Lightweight login form submit / SPA button password capture (never logs plaintext)
            append("var _pLast=0;")
            append("var _pAttr=['login','log-in','log_in','signin','sign-in','sign_in','signup','sign-up','sign_up'];")
            append("var _pText=['login','signin','signup','登录','登陆','注册','登入'];")
            append("function _pAnc(el,tag,maxD){tag=tag.toUpperCase();for(var i=0;i<=maxD&&el;i++,el=el.parentElement){if(el.tagName===tag)return el;}return null;}")
            append("function _pHas(s,arr){if(!s)return false;for(var i=0;i<arr.length;i++){if(s.indexOf(arr[i])!==-1)return true;}return false;}")
            append("function _pFindPass(t){if(!t)return null;if(t.tagName==='INPUT'&&t.type==='password')return t;")
            append("var f=t.form||_pAnc(t,'form',5);if(f){var ins=f.getElementsByTagName('input');for(var i=0;i<ins.length;i++){var x=ins[i];if(x.type==='password'&&x.form===f){var r=x.getBoundingClientRect();if(r.width>0&&r.height>0)return x;}}return null;}")
            append("if(typeof t.getBoundingClientRect!=='function')return null;var o=t.getBoundingClientRect();if(o.width<=0||o.height<=0)return null;")
            append("var all=document.getElementsByTagName('input'),best=null,bestD=1e9;for(var j=0;j<all.length;j++){var g=all[j];if(g.type==='password'&&!g.form){var mr=g.getBoundingClientRect();if(mr.width>0&&mr.height>0){var dx=Math.abs((o.left+o.right)/2-(mr.left+mr.right)/2),dy=Math.abs((o.top+o.bottom)/2-(mr.top+mr.bottom)/2);if(dx<=260&&dy<=320&&dx+dy<bestD){bestD=dx+dy;best=g;}}}}return best;}")
            append("function _pFindUser(c,p,needVal){if(!c||!p)return null;var ins=c.getElementsByTagName('input');for(var i=0;i<ins.length;i++){var u=ins[i];if(u.form===p.form&&(!needVal||u.value)&&(u.type==='text'||u.type==='email'||u.type==='number'||u.type==='tel')&&u.getClientRects().length&&!u.hidden&&u.getAttribute('aria-hidden')!=='true')return u;}return null;}")
            append("function _pFindBox(t,p){if(!t||!p)return null;var f=_pAnc(t,'form',5);if(f&&f.contains(p))return f;var fb=null;if(t.tagName==='INPUT')t=t.parentElement;for(var i=0;i<6&&t;i++,t=t.parentElement){if(t.contains(p)){if(!fb)fb=t;if(_pFindUser(t,p,false))return t;}}return fb;}")
            append("function _pCapture(t){if(!_passCapVal||!t||Date.now()-_pLast<500)return;var p=_pFindPass(t);if(!p||!p.value)return;var c=_pFindBox(t,p);if(!c)return;_pLast=Date.now();var u=_pFindUser(c,p,true);try{bridge.send(tok,JSON.stringify({id:'',action:'page.passwordSubmit',params:{user:u?String(u.value):'',pass:String(p.value)}}));}catch(_){}}")
            append("document.addEventListener('submit',function(ev){if(_passCapVal&&ev&&ev.target)_pCapture(ev.target);},true);")
            append("document.addEventListener('click',function(ev){if(!_passCapVal||!ev||!ev.target)return;var t=ev.target;for(var i=0;i<5&&t;i++,t=t.parentElement){var tn=t.tagName,ty=t.getAttribute&&String(t.getAttribute('type')||'').toLowerCase();if(tn==='BUTTON'||(tn==='INPUT'&&(ty==='button'||ty==='submit'))||(tn==='DIV'&&t.getAttribute&&t.getAttribute('role')==='button')||(tn==='A'&&t.getAttribute&&!t.getAttribute('href'))){var cn=String(t.className||'').toLowerCase(),id=String(t.id||'').toLowerCase(),tx=String(t.innerText||t.value||'').replace(/\\s/g,'').toLowerCase();if(ty==='submit'||_pHas(cn,_pAttr)||_pHas(id,_pAttr)||_pHas(tx,_pText)){_pCapture(t);}return;}}},true);")
            append("})();")
        }
    }

    fun buildUpdateClipboardModeScript(token: String, mode: String): String {
        val normalized = when (mode.lowercase()) {
            "allow", "block", "ask" -> mode.lowercase()
            else -> "ask"
        }
        val qToken = JSONObject.quote(token)
        val qMode = JSONObject.quote(normalized)
        return "(function(){'use strict';try{var fn=window[Symbol.for('hoshimi.pagehelpers.cfg')];if(typeof fn==='function')fn($qToken,$qMode);}catch(_){}})();"
    }
}
