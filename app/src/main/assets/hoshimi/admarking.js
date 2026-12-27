'use strict';

// Interactive "Mark Ad" element picker running inside a closed IIFE with a Shadow-DOM toolbar.
// Receives `(hToken, hNativeName)` from native injection; never pollutes global `window`.
const MARKER_KEY = Symbol.for('hoshimi.admarking.active');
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
    background: rgba(239, 68, 68, 0.18);
    box-sizing: border-box;
    pointer-events: none;
    display: none;
    border-radius: 4px;
  }
  .bar {
    position: fixed;
    left: 12px;
    right: 12px;
    bottom: 14px;
    background: #181c24;
    color: #f3f4f6;
    border: 1px solid #303746;
    border-radius: 14px;
    padding: 10px 12px;
    pointer-events: auto;
    font-family: system-ui, -apple-system, sans-serif;
    box-shadow: 0 8px 24px rgba(0,0,0,0.4);
  }
  .sel {
    font-family: ui-monospace, monospace;
    font-size: 12px;
    color: #93c5fd;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    margin-bottom: 8px;
  }
  .row {
    display: flex;
    gap: 6px;
    flex-wrap: wrap;
  }
  button {
    flex: 1;
    min-width: 64px;
    border: 1px solid #374151;
    background: #242b38;
    color: #f3f4f6;
    border-radius: 8px;
    padding: 8px 6px;
    font-size: 13px;
    cursor: pointer;
  }
  button.primary {
    background: #2563eb;
    border-color: #2563eb;
    color: #ffffff;
    font-weight: 600;
  }
  button:disabled {
    opacity: 0.4;
  }
`;

const hlBox = document.createElement('div');
hlBox.className = 'hl';

const bar = document.createElement('div');
bar.className = 'bar';

const selLabel = document.createElement('div');
selLabel.className = 'sel';
selLabel.textContent = '点击页面上的广告元素进行标记';

const row = document.createElement('div');
row.className = 'row';

const parentBtn = document.createElement('button');
parentBtn.textContent = '扩大(父)';
parentBtn.disabled = true;

const childBtn = document.createElement('button');
childBtn.textContent = '缩小(子)';
childBtn.disabled = true;

const saveBtn = document.createElement('button');
saveBtn.className = 'primary';
saveBtn.textContent = '隐藏并保存';
saveBtn.disabled = true;

const exitBtn = document.createElement('button');
exitBtn.textContent = '退出';

row.append(parentBtn, childBtn, saveBtn, exitBtn);
bar.append(selLabel, row);
shadow.append(style, hlBox, bar);
(document.body || document.documentElement).appendChild(hostEl);

let selectedEl = null;
let childHistory = [];
let currentSelector = '';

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

function refreshHighlight() {
  if (!selectedEl) {
    hlBox.style.display = 'none';
    parentBtn.disabled = true;
    childBtn.disabled = true;
    saveBtn.disabled = true;
    selLabel.textContent = '点击页面上的广告元素进行标记';
    return;
  }
  const rect = selectedEl.getBoundingClientRect();
  hlBox.style.display = 'block';
  hlBox.style.left = rect.left + 'px';
  hlBox.style.top = rect.top + 'px';
  hlBox.style.width = Math.max(rect.width, 4) + 'px';
  hlBox.style.height = Math.max(rect.height, 4) + 'px';

  currentSelector = computeSelector(selectedEl);
  let count = 0;
  if (currentSelector) {
    try { count = document.querySelectorAll(currentSelector).length; } catch (_) {}
  }
  selLabel.textContent = currentSelector
    ? currentSelector + '  (' + count + ' 处匹配)'
    : '无法为该根节点生成选择器';

  const canGoParent = Boolean(
    selectedEl.parentElement &&
    selectedEl.parentElement !== document.body &&
    selectedEl.parentElement !== document.documentElement
  );
  parentBtn.disabled = !canGoParent;
  childBtn.disabled = childHistory.length === 0 && !selectedEl.firstElementChild;
  saveBtn.disabled = !currentSelector;
}

function onDocumentClick(ev) {
  if (ev.target === hostEl || hostEl.contains(ev.target)) return;
  ev.preventDefault();
  ev.stopPropagation();
  ev.stopImmediatePropagation();

  const target = ev.target;
  if (!target || target === document.body || target === document.documentElement) return;
  selectedEl = target;
  childHistory = [];
  refreshHighlight();
}

parentBtn.addEventListener('click', (ev) => {
  ev.stopPropagation();
  if (!selectedEl || !selectedEl.parentElement) return;
  const p = selectedEl.parentElement;
  if (p === document.body || p === document.documentElement) return;
  childHistory.push(selectedEl);
  selectedEl = p;
  refreshHighlight();
});

childBtn.addEventListener('click', (ev) => {
  ev.stopPropagation();
  if (childHistory.length > 0) {
    selectedEl = childHistory.pop();
    refreshHighlight();
  } else if (selectedEl && selectedEl.firstElementChild) {
    selectedEl = selectedEl.firstElementChild;
    refreshHighlight();
  }
});

saveBtn.addEventListener('click', (ev) => {
  ev.stopPropagation();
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
});

exitBtn.addEventListener('click', (ev) => {
  ev.stopPropagation();
  cleanup();
});

function onScrollOrResize() {
  if (selectedEl) refreshHighlight();
}

function cleanup() {
  document.removeEventListener('click', onDocumentClick, true);
  window.removeEventListener('scroll', onScrollOrResize, true);
  window.removeEventListener('resize', onScrollOrResize);
  if (hostEl.parentNode) hostEl.parentNode.removeChild(hostEl);
  delete window[MARKER_KEY];
}

document.addEventListener('click', onDocumentClick, true);
window.addEventListener('scroll', onScrollOrResize, true);
window.addEventListener('resize', onScrollOrResize);
window[MARKER_KEY] = { cleanup: cleanup };
