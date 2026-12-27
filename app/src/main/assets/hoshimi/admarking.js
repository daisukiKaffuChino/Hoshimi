'use strict';

// Interactive "Mark Ad" element picker running inside a closed IIFE.
// Only renders a closed Shadow-DOM red highlight box; all controls live in the native Material 3 bar.
// Receives `(hToken, hNativeName)` from native injection; never pollutes global `window`.
const MARKER_KEY = Symbol.for('hoshimi.admarking.active');
const PREVIEW_STYLE_ID = 'hoshimi-admark-preview';

if (window[MARKER_KEY] && typeof window[MARKER_KEY].cleanup === 'function') {
  window[MARKER_KEY].cleanup();
}

const nativeBridge = window[hNativeName];
if (!nativeBridge || typeof nativeBridge.send !== 'function') {
  return;
}

const hostEl = document.createElement('div');
hostEl.style.cssText = 'position:fixed;inset:0;pointer-events:none;z-index:2147483647;';
const shadow = hostEl.attachShadow({ mode: 'closed' });

const style = document.createElement('style');
style.textContent = `
  .hl {
    position: fixed;
    border: 2px solid #ef4444;
    background: rgba(239, 68, 68, 0.16);
    box-sizing: border-box;
    pointer-events: none;
    display: none;
    border-radius: 4px;
  }
`;

const hlBox = document.createElement('div');
hlBox.className = 'hl';
shadow.append(style, hlBox);
(document.body || document.documentElement).appendChild(hostEl);

let selectedEl = null;
let childHistory = [];
let currentSelector = '';
let matchCount = 0;
let canExpand = false;
let canShrink = false;
let previewing = false;

function escapeIdent(ident) {
  if (typeof CSS !== 'undefined' && typeof CSS.escape === 'function') {
    return CSS.escape(ident);
  }
  return ident.replace(/([^\w-])/g, '\\$1');
}

function computeSelector(el) {
  if (!el || el === document.body || el === document.documentElement) return '';
  if (el.id && /^[A-Za-z_][\w-]{0,60}$/.test(el.id)) {
    return '#' + escapeIdent(el.id);
  }
  const parts = [];
  let cur = el;
  let depth = 0;
  while (cur && cur.nodeType === 1 && cur !== document.body && cur !== document.documentElement && depth < 4) {
    let seg = cur.tagName.toLowerCase();
    if (cur.id && /^[A-Za-z_][\w-]{0,60}$/.test(cur.id)) {
      parts.unshift('#' + escapeIdent(cur.id));
      break;
    }
    const classes = Array.from(cur.classList || [])
      .filter((c) => c && c.length <= 40 && !/^(active|hover|focus|show|open|selected)$/i.test(c))
      .slice(0, 2);
    if (classes.length > 0) {
      seg += '.' + classes.map(escapeIdent).join('.');
    } else if (cur.parentElement) {
      const siblings = Array.from(cur.parentElement.children).filter((s) => s.tagName === cur.tagName);
      if (siblings.length > 1) {
        seg += ':nth-of-type(' + (siblings.indexOf(cur) + 1) + ')';
      }
    }
    parts.unshift(seg);
    cur = cur.parentElement;
    depth++;
  }
  return parts.join(' > ');
}

function removePreviewStyle() {
  const existing = document.getElementById(PREVIEW_STYLE_ID);
  if (existing && existing.parentNode) {
    existing.parentNode.removeChild(existing);
  }
}

function setPreview(enabled) {
  previewing = Boolean(enabled && currentSelector);
  if (previewing) {
    let s = document.getElementById(PREVIEW_STYLE_ID);
    if (!s) {
      s = document.createElement('style');
      s.id = PREVIEW_STYLE_ID;
      (document.head || document.documentElement).appendChild(s);
    }
    s.textContent = currentSelector + ' { display: none !important; }';
    hlBox.style.display = 'none';
  } else {
    removePreviewStyle();
    updateHighlightRect();
  }
}

function updateHighlightRect() {
  if (!selectedEl || previewing) {
    hlBox.style.display = 'none';
    return;
  }
  const rect = selectedEl.getBoundingClientRect();
  hlBox.style.display = 'block';
  hlBox.style.left = rect.left + 'px';
  hlBox.style.top = rect.top + 'px';
  hlBox.style.width = Math.max(rect.width, 4) + 'px';
  hlBox.style.height = Math.max(rect.height, 4) + 'px';
}

function emitState() {
  nativeBridge.send(
    hToken,
    JSON.stringify({
      id: '',
      action: 'adblock.markState',
      params: {
        selector: currentSelector,
        matchCount: matchCount,
        canExpand: canExpand,
        canShrink: canShrink,
        previewing: previewing
      }
    })
  );
}

function refreshSelection() {
  if (!selectedEl) {
    currentSelector = '';
    matchCount = 0;
    canExpand = false;
    canShrink = false;
    hlBox.style.display = 'none';
    emitState();
    return;
  }
  currentSelector = computeSelector(selectedEl);
  matchCount = 0;
  if (currentSelector) {
    try {
      matchCount = document.querySelectorAll(currentSelector).length;
    } catch (_) {}
  }
  canExpand = Boolean(
    selectedEl.parentElement &&
    selectedEl.parentElement !== document.body &&
    selectedEl.parentElement !== document.documentElement
  );
  canShrink = Boolean(childHistory.length > 0 || selectedEl.firstElementChild);
  updateHighlightRect();
  emitState();
}

function onDocumentClick(ev) {
  if (ev.target === hostEl || hostEl.contains(ev.target)) return;
  ev.preventDefault();
  ev.stopPropagation();
  ev.stopImmediatePropagation();

  const target = ev.target;
  if (!target || target === document.body || target === document.documentElement) return;
  setPreview(false);
  selectedEl = target;
  childHistory = [];
  refreshSelection();
}

function expand() {
  if (!selectedEl || !selectedEl.parentElement) return;
  const p = selectedEl.parentElement;
  if (p === document.body || p === document.documentElement) return;
  setPreview(false);
  childHistory.push(selectedEl);
  selectedEl = p;
  refreshSelection();
}

function shrink() {
  if (!selectedEl) return;
  setPreview(false);
  if (childHistory.length > 0) {
    selectedEl = childHistory.pop();
    refreshSelection();
  } else if (selectedEl.firstElementChild) {
    selectedEl = selectedEl.firstElementChild;
    refreshSelection();
  }
}

function togglePreview() {
  if (!currentSelector) return;
  setPreview(!previewing);
  emitState();
}

function confirmAndHide() {
  if (!currentSelector) return;
  try {
    const matched = document.querySelectorAll(currentSelector);
    matched.forEach((node) => {
      node.style.setProperty('display', 'none', 'important');
    });
  } catch (_) {}

  nativeBridge.send(
    hToken,
    JSON.stringify({
      id: '',
      action: 'adblock.addCosmetic',
      params: {
        domain: location.hostname || '',
        selector: currentSelector
      }
    })
  );
  cleanup();
}

function onScrollOrResize() {
  if (selectedEl && !previewing) {
    updateHighlightRect();
  }
}

function cleanup() {
  removePreviewStyle();
  document.removeEventListener('click', onDocumentClick, true);
  window.removeEventListener('scroll', onScrollOrResize, true);
  window.removeEventListener('resize', onScrollOrResize);
  if (hostEl.parentNode) hostEl.parentNode.removeChild(hostEl);
  delete window[MARKER_KEY];
}

document.addEventListener('click', onDocumentClick, true);
window.addEventListener('scroll', onScrollOrResize, true);
window.addEventListener('resize', onScrollOrResize);
window[MARKER_KEY] = {
  expand: expand,
  shrink: shrink,
  togglePreview: togglePreview,
  confirmAndHide: confirmAndHide,
  cleanup: cleanup
};
emitState();
