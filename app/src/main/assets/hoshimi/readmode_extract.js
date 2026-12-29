'use strict';

// Clean-room Readability-inspired main content extractor + themed reader overlay.
// Runs inside a closed IIFE; exits cleanly restoring the original scroll offset.
(function () {
  const KEY = Symbol.for('hoshimi.readmode.active');
  const AUTO_ONLY_KEY = Symbol.for('hoshimi.readmode.autoOnly');
  const autoOnly = Boolean(window[AUTO_ONLY_KEY]);
  delete window[AUTO_ONLY_KEY];

  if (window[KEY] && typeof window[KEY].exit === 'function') {
    window[KEY].exit();
    return JSON.stringify({ active: false, nextUrl: '' });
  }

  const savedScrollY = window.scrollY || document.documentElement.scrollTop || 0;

  function hasCjk(text) {
    return /[\u4e00-\u9fff\u3040-\u30ff\uac00-\ud7af]/.test(text || '');
  }

  const titleMinLen = hasCjk(document.title) ? 45 : 120;

  function scoreNode(node) {
    if (!node || !node.textContent) return 0;
    const text = node.textContent.trim();
    const minLen = hasCjk(text) ? Math.min(titleMinLen, 45) : titleMinLen;
    if (text.length < minLen) return 0;
    const pCount = node.querySelectorAll('p').length;
    const linkTextLen = Array.from(node.querySelectorAll('a'))
      .reduce((acc, a) => acc + (a.textContent ? a.textContent.length : 0), 0);
    const linkDensity = linkTextLen / Math.max(text.length, 1);
    if (linkDensity > 0.45) return 0;
    const tagBonus = (node.tagName === 'ARTICLE' || node.tagName === 'MAIN') ? 250 : 0;
    return text.length * (1 - linkDensity) + pCount * 40 + tagBonus;
  }

  function findBestContainer() {
    const candidates = Array.from(document.querySelectorAll('article, main, [role="main"], section, div'));
    let best = null;
    let bestScore = 0;
    for (const el of candidates) {
      const s = scoreNode(el);
      if (s > bestScore) {
        bestScore = s;
        best = el;
      }
    }
    return { node: best || document.body, score: bestScore };
  }

  function findNextPageUrl() {
    const relNext = document.querySelector('a[rel="next"], link[rel="next"]');
    if (relNext && relNext.href) return relNext.href;
    const anchors = Array.from(document.querySelectorAll('a[href]'));
    for (const a of anchors) {
      const t = (a.textContent || '').trim().toLowerCase();
      if (/^(下一章|下一页|下页|next|next chapter|next page)$/.test(t)) {
        return /^https?:\/\//i.test(a.href || '') ? a.href : '';
      }
    }
    return '';
  }

  function sanitizeClone(sourceEl) {
    const clone = sourceEl.cloneNode(true);
    const stripSelector = 'script, style, noscript, iframe, nav, aside, footer, header, form, button, .ad, .ads, .advertisement, .share, .comments';
    clone.querySelectorAll(stripSelector).forEach((n) => n.remove());
    clone.querySelectorAll('*').forEach((n) => {
      n.removeAttribute('style');
      n.removeAttribute('class');
      const attrs = Array.from(n.attributes);
      for (let i = 0; i < attrs.length; i++) {
        const name = attrs[i].name.toLowerCase();
        if (name.startsWith('on')) {
          n.removeAttribute(attrs[i].name);
        } else if ((name === 'href' || name === 'src') && /^\s*(javascript|data|vbscript):/i.test(attrs[i].value || '')) {
          n.removeAttribute(attrs[i].name);
        }
      }
    });
    return clone.innerHTML;
  }

  const bestResult = findBestContainer();
  if (autoOnly && bestResult.score <= 0) {
    return JSON.stringify({ active: false, nextUrl: '' });
  }
  const container = bestResult.node;
  const title = (document.querySelector('h1')?.textContent || document.title || location.hostname).trim();
  const contentHtml = sanitizeClone(container);
  const nextPageUrl = findNextPageUrl();

  const host = document.createElement('div');
  host.style.cssText = 'position:fixed;inset:0;z-index:2147483646;';
  const shadow = host.attachShadow({ mode: 'open' });

  const themes = {
    paper: { bg: '#F8FAFC', fg: '#111827', bar: '#F1F5F9', border: '#CBD5E1', accent: '#1E4D8C', swatch: '#FFFFFF' },
    sepia: { bg: '#F6EEDC', fg: '#3B2F2F', bar: '#ECE0C7', border: '#DFD0B0', accent: '#8A5A2B', swatch: '#F6EEDC' },
    night: { bg: '#0F1419', fg: '#EEF2F6', bar: '#151C24', border: '#2B3542', accent: '#93C5FD', swatch: '#1A222C' }
  };
  let curTheme = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'night' : 'paper';
  let fontSize = 18;
  let lineHeight = 1.75;

  const style = document.createElement('style');
  const wrap = document.createElement('div');
  wrap.className = 'rm-wrap';

  const toolbar = document.createElement('div');
  toolbar.className = 'rm-bar';
  toolbar.innerHTML =
    '<button data-act="paper"><span class="rm-swatch" style="background:#FFFFFF"></span>纸白</button>' +
    '<button data-act="sepia"><span class="rm-swatch" style="background:#F6EEDC"></span>护眼</button>' +
    '<button data-act="night"><span class="rm-swatch" style="background:#1A222C"></span>暗夜</button>' +
    '<button data-act="dec">A-</button>' +
    '<button data-act="inc">A+</button>' +
    '<button data-act="exit" class="exit">退出</button>';

  const article = document.createElement('article');
  article.className = 'rm-article';
  const h1 = document.createElement('h1');
  h1.textContent = title;
  const bodyDiv = document.createElement('div');
  bodyDiv.className = 'rm-body';
  bodyDiv.innerHTML = contentHtml;
  article.append(h1, bodyDiv);

  if (nextPageUrl) {
    const nextBtn = document.createElement('a');
    nextBtn.className = 'rm-next';
    nextBtn.href = nextPageUrl;
    nextBtn.textContent = '下一章 / 下一页 →';
    article.appendChild(nextBtn);
  }

  function applyTheme() {
    const t = themes[curTheme] || themes.paper;
    toolbar.querySelectorAll('button').forEach((btn) => {
      const act = btn.getAttribute('data-act');
      btn.setAttribute('data-active', act === curTheme ? 'true' : 'false');
    });
    style.textContent = `
      .rm-wrap {
        position: fixed; inset: 0; overflow-y: auto;
        background: ${t.bg}; color: ${t.fg};
        font-family: Georgia, "Noto Serif SC", serif;
        -webkit-overflow-scrolling: touch;
      }
      .rm-bar {
        position: sticky; top: 0; display: flex; gap: 6px;
        padding: calc(8px + env(safe-area-inset-top)) 12px 8px;
        background: ${t.bar}; border-bottom: 1px solid ${t.border};
        font-family: system-ui, -apple-system, sans-serif;
      }
      .rm-bar button {
        flex: 1; display: inline-flex; align-items: center; justify-content: center; gap: 4px;
        min-height: 44px; border: 1px solid ${t.border}; background: ${t.bg}; color: ${t.fg};
        border-radius: 8px; padding: 6px 4px; font-size: 12px; font-weight: 500; cursor: pointer;
        transition: border-color 160ms ease, color 160ms ease;
      }
      .rm-bar button[data-active="true"] {
        border-color: ${t.accent}; border-width: 1.5px; color: ${t.accent}; font-weight: 600;
      }
      .rm-bar button.exit { font-weight: 600; color: ${t.accent}; }
      .rm-swatch {
        width: 12px; height: 12px; border-radius: 999px;
        border: 1px solid rgba(100,116,139,0.55); flex-shrink: 0;
      }
      .rm-article {
        max-width: 680px; margin: 0 auto; padding: 20px 20px calc(72px + env(safe-area-inset-bottom));
        font-size: ${fontSize}px; line-height: ${lineHeight};
      }
      .rm-article h1 { font-size: 1.45em; line-height: 1.35; margin: 0 0 18px; }
      .rm-article img { max-width: 100%; height: auto; border-radius: 8px; }
      .rm-article p { margin: 0 0 1em; }
      .rm-next {
        display: block; margin-top: 28px; padding: 14px; text-align: center;
        border: 1px solid ${t.border}; border-radius: 12px; color: ${t.accent}; text-decoration: none;
        font-family: system-ui, sans-serif; font-size: 14px; font-weight: 500;
      }
      @media (prefers-reduced-motion: reduce) {
        * { transition: none !important; animation: none !important; }
      }
    `;
  }

  function exit() {
    if (host.parentNode) host.parentNode.removeChild(host);
    document.documentElement.style.overflow = '';
    window.scrollTo(0, savedScrollY);
    delete window[KEY];
  }

  toolbar.addEventListener('click', (ev) => {
    const btn = ev.target.closest('button');
    if (!btn) return;
    const act = btn.getAttribute('data-act');
    if (act === 'paper' || act === 'sepia' || act === 'night') {
      curTheme = act;
      applyTheme();
    } else if (act === 'dec') {
      fontSize = Math.max(13, fontSize - 2);
      applyTheme();
    } else if (act === 'inc') {
      fontSize = Math.min(28, fontSize + 2);
      applyTheme();
    } else if (act === 'exit') {
      exit();
    }
  });

  applyTheme();
  wrap.append(toolbar, article);
  shadow.append(style, wrap);
  document.documentElement.style.overflow = 'hidden';
  (document.body || document.documentElement).appendChild(host);
  window[KEY] = { exit: exit };
  return JSON.stringify({ active: true, nextUrl: nextPageUrl || '' });
})();
