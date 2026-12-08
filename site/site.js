const ACCENT_THEME_COLORS = {
  lavender: '#100D17',
  butter: '#12100C',
  sky: '#0A1017',
  coral: '#150E0F',
  sage: '#0B1310',
  amber: '#140F0A',
};

function initAccentSwitcher() {
  const buttons = Array.from(document.querySelectorAll('[data-set-accent]'));
  const themeMeta = document.querySelector('meta[name="theme-color"]');

  function applyAccent(accent, persist) {
    if (!Object.hasOwn(ACCENT_THEME_COLORS, accent)) return;
    if (accent === 'lavender') {
      delete document.documentElement.dataset.accent;
    } else {
      document.documentElement.dataset.accent = accent;
    }
    if (themeMeta) {
      themeMeta.setAttribute('content', ACCENT_THEME_COLORS[accent]);
    }
    for (const button of buttons) {
      button.setAttribute('aria-pressed', String(button.dataset.setAccent === accent));
    }
    if (persist) {
      try {
        localStorage.setItem('butterfin-accent', accent);
      } catch (_) {}
    }
  }

  const initial = document.documentElement.dataset.accent || 'lavender';
  applyAccent(initial, false);

  for (const button of buttons) {
    button.addEventListener('click', () => {
      applyAccent(button.dataset.setAccent, true);
    });
  }
}

function initTabs() {
  const tablist = document.querySelector('.tablist');
  if (!tablist) return;

  const tabs = Array.from(tablist.querySelectorAll('[role="tab"]'));
  const panels = tabs
    .map((tab) => document.querySelector(`[role="tabpanel"][aria-labelledby="${tab.id}"]`))
    .filter(Boolean);
  const nativeFocusgroup = Object.hasOwn(HTMLElement.prototype, 'focusGroup');

  function activateTab(selectedTab, moveFocus) {
    for (let i = 0; i < tabs.length; i += 1) {
      const tab = tabs[i];
      const panel = panels[i];
      const isSelected = tab === selectedTab;
      tab.setAttribute('aria-selected', String(isSelected));
      tab.toggleAttribute('focusgroupstart', isSelected);
      if (!nativeFocusgroup) {
        tab.tabIndex = isSelected ? 0 : -1;
      }
      if (panel) {
        if (isSelected) {
          panel.removeAttribute('hidden');
          panel.setAttribute('tabindex', '0');
        } else {
          panel.hidden = 'until-found';
          panel.removeAttribute('tabindex');
        }
      }
    }

    selectedTab.scrollIntoView({
      block: 'nearest',
      inline: 'nearest',
      container: 'nearest',
    });

    if (moveFocus) {
      selectedTab.focus();
    }
  }

  const initialTab = tabs.find((t) => t.getAttribute('aria-selected') === 'true') || tabs[0];
  if (initialTab && !nativeFocusgroup) {
    for (const tab of tabs) {
      tab.tabIndex = tab === initialTab ? 0 : -1;
    }
  }

  for (const tab of tabs) {
    tab.addEventListener('click', () => activateTab(tab, false));
    tab.addEventListener('focus', () => {
      if (tab.getAttribute('aria-selected') !== 'true') {
        activateTab(tab, false);
      }
    });
  }

  if (!nativeFocusgroup) {
    tablist.addEventListener('keydown', (event) => {
      const index = tabs.indexOf(document.activeElement);
      if (index === -1) return;

      const isRtl = getComputedStyle(tablist).direction === 'rtl';
      const prevKey = isRtl ? 'ArrowRight' : 'ArrowLeft';
      const nextKey = isRtl ? 'ArrowLeft' : 'ArrowRight';

      let nextIndex = -1;
      if (event.key === nextKey) nextIndex = (index + 1) % tabs.length;
      if (event.key === prevKey) nextIndex = (index - 1 + tabs.length) % tabs.length;
      if (event.key === 'Home') nextIndex = 0;
      if (event.key === 'End') nextIndex = tabs.length - 1;

      if (nextIndex !== -1) {
        event.preventDefault();
        activateTab(tabs[nextIndex], true);
      }
    });
  }

  for (let i = 0; i < panels.length; i += 1) {
    panels[i].addEventListener('beforematch', () => {
      activateTab(tabs[i], false);
    });
  }
}

initAccentSwitcher();
initTabs();
