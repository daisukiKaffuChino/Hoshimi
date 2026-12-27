(function () {
  'use strict';

  const BRIDGE_KEY = Symbol.for('hoshimi.internal.bridge.v1');
  const getBridge = () => window[BRIDGE_KEY] || null;

  const form = document.getElementById('searchForm');
  const input = document.getElementById('searchInput');
  const clearBtn = document.getElementById('searchClearBtn');
  const suggestList = document.getElementById('suggestList');
  const shortcutsGrid = document.getElementById('shortcutsGrid');

  let debounceTimer = null;
  let requestSeq = 0;
  let currentTheme = null;
  let isIncognito = false;
  const darkMedia = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

  function applyIncognito(flag) {
    isIncognito = !!flag;
    document.documentElement.classList.toggle('incognito', isIncognito);
    document.body.classList.toggle('incognito', isIncognito);
    const root = document.documentElement.style;
    if (isIncognito) {
      root.removeProperty('--md-sys-color-primary');
      root.removeProperty('--md-sys-color-primary-container');
      root.removeProperty('--md-sys-color-on-primary-container');
      root.removeProperty('--md-sys-color-surface');
      root.removeProperty('--md-sys-color-surface-container-lowest');
    } else if (currentTheme) {
      applyTheme(currentTheme);
    }
  }

  function applyTheme(theme) {
    if (!theme) return;
    currentTheme = theme;
    if (isIncognito) return;
    const isDark = !!(darkMedia && darkMedia.matches);
    const root = document.documentElement.style;
    root.setProperty('--md-sys-color-primary', isDark ? theme.darkPrimary : theme.lightPrimary);
    root.setProperty('--md-sys-color-primary-container', isDark ? theme.darkContainer : theme.lightContainer);
    root.setProperty('--md-sys-color-on-primary-container', isDark ? theme.darkOnContainer : theme.lightOnContainer);
    if (!isDark && theme.paperLight) {
      root.setProperty('--md-sys-color-surface', theme.paperLight);
    } else if (isDark) {
      root.removeProperty('--md-sys-color-surface');
    }
    if (!isDark && theme.cardLight) {
      root.setProperty('--md-sys-color-surface-container-lowest', theme.cardLight);
    } else if (isDark) {
      root.removeProperty('--md-sys-color-surface-container-lowest');
    }
  }

  if (darkMedia && darkMedia.addEventListener) {
    darkMedia.addEventListener('change', () => applyTheme(currentTheme));
  }

  function renderShortcuts() {
    const bridge = getBridge();
    const items = [{ kind: 'bookmarks', title: '书签', badge: '★' }];

    if (bridge) {
      try {
        const snapshot = bridge.callSync('home.snapshot', {});
        if (snapshot && typeof snapshot.isIncognito === 'boolean') {
          applyIncognito(snapshot.isIncognito);
        }
        if (snapshot && snapshot.theme) {
          applyTheme(snapshot.theme);
        }
        if (snapshot && Array.isArray(snapshot.bookmarks) && snapshot.bookmarks.length > 0) {
          snapshot.bookmarks.slice(0, 14).forEach((b) => {
            const label = (b.title || b.url || '').trim();
            items.push({
              kind: 'bookmark',
              id: b.id || '',
              title: label,
              url: b.url || '',
              badge: (label || '?').charAt(0).toUpperCase()
            });
          });
        }
      } catch (_) {
        // Keep bookmarks + add controls if memory snapshot is not yet available
      }
    }

    items.push({ kind: 'add', title: '添加', badge: '+' });

    if (!shortcutsGrid) return;
    shortcutsGrid.textContent = '';
    items.forEach((item) => {
      const card = document.createElement('div');
      card.className = item.kind === 'add' ? 'shortcut shortcut-add' : 'shortcut';
      card.setAttribute('role', 'button');
      card.setAttribute('tabindex', '0');

      const icon = document.createElement('div');
      icon.className = 'shortcut-icon';
      icon.textContent = item.badge || '•';

      const label = document.createElement('div');
      label.className = 'shortcut-label';
      label.textContent = item.title;

      card.appendChild(icon);
      card.appendChild(label);

      if (item.kind === 'bookmarks') {
        card.addEventListener('click', () => {
          const b = getBridge();
          if (b) {
            b.send('bookmarks.openNative', {}).catch(() => {
              window.location.href = '/hoshimi/bookmarks.html';
            });
          } else {
            window.location.href = '/hoshimi/bookmarks.html';
          }
        });
      } else if (item.kind === 'add') {
        card.addEventListener('click', () => {
          const b = getBridge();
          if (b) {
            b.send('bookmarks.add', {}).catch(() => {});
          }
        });
      } else {
        let pressTimer = null;
        let longPressTriggered = false;
        let startX = 0;
        let startY = 0;

        const openManage = () => {
          const b = getBridge();
          if (b) {
            b.send('bookmarks.manage', {
              id: item.id,
              title: item.title,
              url: item.url
            }).catch(() => {});
          }
        };

        const cancelPress = () => {
          if (pressTimer !== null) {
            clearTimeout(pressTimer);
            pressTimer = null;
          }
        };

        card.addEventListener('touchstart', (ev) => {
          if (!ev.touches || ev.touches.length !== 1) return;
          longPressTriggered = false;
          startX = ev.touches[0].clientX;
          startY = ev.touches[0].clientY;
          cancelPress();
          pressTimer = setTimeout(() => {
            pressTimer = null;
            longPressTriggered = true;
            openManage();
          }, 480);
        }, { passive: true });

        card.addEventListener('touchmove', (ev) => {
          if (pressTimer === null || !ev.touches || ev.touches.length !== 1) return;
          const dx = Math.abs(ev.touches[0].clientX - startX);
          const dy = Math.abs(ev.touches[0].clientY - startY);
          if (dx > 10 || dy > 10) {
            cancelPress();
          }
        }, { passive: true });

        card.addEventListener('touchend', cancelPress);
        card.addEventListener('touchcancel', cancelPress);

        card.addEventListener('contextmenu', (ev) => {
          ev.preventDefault();
          cancelPress();
          if (!longPressTriggered) {
            longPressTriggered = true;
            openManage();
          }
        });

        card.addEventListener('click', (ev) => {
          if (longPressTriggered) {
            ev.preventDefault();
            longPressTriggered = false;
            return;
          }
          navigate(item.url);
        });
      }

      shortcutsGrid.appendChild(card);
    });
  }

  function navigate(raw) {
    const trimmed = (raw || '').trim();
    if (!trimmed) return;
    const bridge = getBridge();
    if (bridge) {
      bridge.send('nav.open', { input: trimmed }).catch(() => {});
    }
  }

  function clearSuggestions() {
    if (!suggestList) return;
    suggestList.textContent = '';
    suggestList.classList.remove('visible');
  }

  function renderSuggestions(items) {
    if (!suggestList) return;
    suggestList.textContent = '';
    if (!Array.isArray(items) || items.length === 0) {
      suggestList.classList.remove('visible');
      return;
    }

    items.slice(0, 8).forEach((entry) => {
      const li = document.createElement('li');
      li.className = 'suggest-item';
      li.setAttribute('role', 'option');

      const main = document.createElement('div');
      main.className = 'suggest-main';

      const title = document.createElement('div');
      title.className = 'suggest-title';
      title.textContent = entry.text || entry.url || '';
      main.appendChild(title);

      if (entry.url && entry.url !== entry.text) {
        const sub = document.createElement('div');
        sub.className = 'suggest-sub';
        sub.textContent = entry.url;
        main.appendChild(sub);
      }

      const fillBtn = document.createElement('button');
      fillBtn.type = 'button';
      fillBtn.className = 'suggest-fill';
      fillBtn.textContent = '↖';
      fillBtn.setAttribute('aria-label', '填入搜索词');
      fillBtn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        if (input) {
          input.value = entry.text || entry.url || '';
          input.focus();
          scheduleSuggest(input.value);
        }
      });

      li.appendChild(main);
      li.appendChild(fillBtn);
      li.addEventListener('click', () => {
        navigate(entry.url || entry.text || '');
      });
      suggestList.appendChild(li);
    });

    suggestList.classList.add('visible');
  }

  function scheduleSuggest(query) {
    if (debounceTimer !== null) {
      clearTimeout(debounceTimer);
      debounceTimer = null;
    }
    const trimmed = (query || '').trim();
    if (!trimmed) {
      clearSuggestions();
      return;
    }
    const bridge = getBridge();
    if (!bridge) return;

    const seq = ++requestSeq;
    debounceTimer = setTimeout(() => {
      bridge.send('search.suggest', { query: trimmed })
        .then((res) => {
          if (seq !== requestSeq) return;
          renderSuggestions(res && res.items ? res.items : []);
        })
        .catch(() => {
          if (seq === requestSeq) clearSuggestions();
        });
    }, 140);
  }

  function updateClearButton() {
    if (!clearBtn || !input) return;
    clearBtn.classList.toggle('visible', input.value.length > 0);
  }

  if (form && input) {
    form.addEventListener('submit', (ev) => {
      ev.preventDefault();
      navigate(input.value);
    });
    input.addEventListener('input', () => {
      updateClearButton();
      scheduleSuggest(input.value);
    });
    input.addEventListener('focus', () => {
      updateClearButton();
      if (input.value.trim()) {
        scheduleSuggest(input.value);
      }
    });
  }

  if (clearBtn && input) {
    clearBtn.addEventListener('click', () => {
      input.value = '';
      updateClearButton();
      clearSuggestions();
      input.focus();
    });
  }

  document.addEventListener('click', (ev) => {
    if (suggestList && !suggestList.contains(ev.target) && ev.target !== input) {
      clearSuggestions();
    }
  });

  window.addEventListener('hoshimi:bridge-ready', renderShortcuts);
  window.addEventListener('hoshimi:bookmarks-updated', renderShortcuts);
  window.addEventListener('hoshimi:incognito', (ev) => {
    applyIncognito(!!(ev && ev.detail && ev.detail.isIncognito));
  });
  renderShortcuts();
})();
