// ==UserScript==
// @name         JoelVDL 悬浮下载圆圈
// @namespace    https://joel.videodl
// @version      1.2.0
// @description  在网页视频右上角显示小下载圆圈：单击后台静默下载，长按选画质或挑选嗅探直链（配合 JoelVDL APK）
// @match        *://*/*
// @grant        none
// @run-at       document-start
// ==/UserScript==

(function () {
  'use strict';

  if (window.__joelVideoDlInjected) return;
  window.__joelVideoDlInjected = true;

  const MEDIA_INCLUDE_RE = /\.(m3u8|mpd|mp4|webm|flv|mov|m4v)(\?|$)/i;
  const MEDIA_EXCLUDE_RE = /(\.ts(\?|$)|\.m4s|\/seg|frag|init\.mp4|range=)/i;
  const MAX_SNIFFED = 12;

  const sniffed = [];
  let lastHref = location.href;
  let overlayRoot = null;
  let menuBackdrop = null;
  const videoButtons = new WeakMap();
  let activeEntries = [];
  let rafScheduled = false;

  function resetIfPageChanged() {
    if (location.href !== lastHref) {
      lastHref = location.href;
      sniffed.length = 0;
    }
  }

  function recordUrl(rawUrl) {
    resetIfPageChanged();
    if (!rawUrl || typeof rawUrl !== 'string') return;
    if (rawUrl.startsWith('blob:') || rawUrl.startsWith('data:')) return;
    let abs = rawUrl;
    try {
      abs = new URL(rawUrl, location.href).href;
    } catch (_) {
      return;
    }
    if (!MEDIA_INCLUDE_RE.test(abs) || MEDIA_EXCLUDE_RE.test(abs)) return;
    if (!sniffed.includes(abs)) {
      sniffed.unshift(abs);
      if (sniffed.length > MAX_SNIFFED) sniffed.length = MAX_SNIFFED;
    }
  }

  // Hook fetch
  if (typeof window.fetch === 'function') {
    const origFetch = window.fetch;
    window.fetch = function (input, init) {
      try {
        const u = typeof input === 'string' ? input : (input && input.url);
        if (u) recordUrl(u);
      } catch (_) {}
      return origFetch.apply(this, arguments);
    };
  }

  // Hook XHR
  if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
    const origOpen = window.XMLHttpRequest.prototype.open;
    window.XMLHttpRequest.prototype.open = function (method, url) {
      try {
        if (url) recordUrl(String(url));
      } catch (_) {}
      return origOpen.apply(this, arguments);
    };
  }

  function detectStreamType(u) {
    const m = u.match(MEDIA_INCLUDE_RE);
    return m && m[1] ? m[1].toUpperCase() : 'VIDEO';
  }

  function shortName(u) {
    try {
      const p = new URL(u).pathname.split('/').filter(Boolean).pop() || u;
      return p.length > 26 ? p.slice(0, 23) + '...' : p;
    } catch (_) {
      return u.slice(0, 26);
    }
  }

  function collectStreams(videoEl) {
    resetIfPageChanged();
    const out = [];
    const addUnique = (u) => {
      if (u && typeof u === 'string' && !u.startsWith('blob:') && !u.startsWith('data:') && !out.includes(u)) {
        out.push(u);
      }
    };
    if (videoEl) {
      addUnique(videoEl.currentSrc);
      addUnique(videoEl.src);
      const sources = videoEl.querySelectorAll('source');
      for (let i = 0; i < sources.length; i++) {
        addUnique(sources[i].src);
      }
    }
    for (let i = 0; i < sniffed.length; i++) {
      addUnique(sniffed[i]);
    }
    return out;
  }

  function resolveContextUrl(videoEl) {
    try {
      const host = (location.hostname || '').toLowerCase();
      if ((host === 'x.com' || host.endsWith('.x.com') || host === 'twitter.com' || host.endsWith('.twitter.com')) && videoEl && videoEl.closest) {
        const article = videoEl.closest('article');
        if (article) {
          const link = article.querySelector('a[href*="/status/"] time')
            ? article.querySelector('a[href*="/status/"] time').closest('a')
            : article.querySelector('a[href*="/status/"]');
          if (link && link.getAttribute('href')) {
            const abs = new URL(link.getAttribute('href'), location.origin).href;
            return abs.replace(/\/(photo|video)\/\d+.*$/i, '');
          }
        }
      }
    } catch (_) {}
    return location.href;
  }

  function buildSchemeUrl(mode, streamUrl, direct, videoEl) {
    const contextUrl = resolveContextUrl(videoEl);
    const params = new URLSearchParams();
    params.set('mode', mode || 'bg');
    params.set('url', contextUrl);
    if (streamUrl) params.set('stream', streamUrl);
    if (direct) params.set('direct', '1');
    const title = (document.title || '视频下载').trim().slice(0, 80);
    params.set('title', title);
    params.set('referer', contextUrl);
    params.set('ua', navigator.userAgent || '');
    const rawCookie = document.cookie || '';
    if (rawCookie && rawCookie.length <= 1200) {
      params.set('cookie', rawCookie);
    }
    return 'joelvideodl://download?' + params.toString();
  }

  function ensureOverlayRoot() {
    const targetParent = document.fullscreenElement || document.documentElement;
    if (!targetParent) return null;
    if (!overlayRoot) {
      overlayRoot = document.createElement('div');
      overlayRoot.id = 'joel-vdl-overlay';
      overlayRoot.style.cssText =
        'position:fixed;inset:0;pointer-events:none;z-index:2147483647;margin:0;padding:0;border:0;';
    }
    if (overlayRoot.parentNode !== targetParent) {
      targetParent.appendChild(overlayRoot);
    }
    return overlayRoot;
  }

  function closeMenu() {
    if (menuBackdrop && menuBackdrop.parentNode) {
      menuBackdrop.parentNode.removeChild(menuBackdrop);
    }
    menuBackdrop = null;
  }

  const ICON_DOWNLOAD =
    '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v12"/><path d="M7 11l5 5 5-5"/><path d="M5 20h14"/></svg>';
  const ICON_CHECK =
    '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="#22c55e" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M5 13l4 4L19 7"/></svg>';

  function flashButtonSuccess(btn) {
    btn.innerHTML = ICON_CHECK;
    btn.style.borderColor = '#22c55e';
    setTimeout(() => {
      btn.innerHTML = ICON_DOWNLOAD;
      btn.style.borderColor = sniffed.length > 0 ? '#3b82f6' : 'rgba(255,255,255,0.75)';
    }, 1200);
  }

  function openMenuForButton(btn, videoEl) {
    closeMenu();
    const root = ensureOverlayRoot();
    if (!root) return;

    const backdrop = document.createElement('div');
    backdrop.style.cssText =
      'position:fixed;inset:0;pointer-events:auto;background:rgba(0,0,0,0.22);z-index:2147483647;';
    backdrop.addEventListener('click', (e) => {
      e.stopPropagation();
      e.preventDefault();
      closeMenu();
    });

    const rect = btn.getBoundingClientRect();
    const menu = document.createElement('div');
    const menuWidth = 230;
    const left = Math.max(8, Math.min(rect.right - menuWidth, window.innerWidth - menuWidth - 8));
    const top = Math.max(8, Math.min(rect.bottom + 6, window.innerHeight - 240));
    menu.style.cssText =
      `position:fixed;left:${left}px;top:${top}px;width:${menuWidth}px;` +
      'background:rgba(17,24,39,0.96);color:#f9fafb;border:1px solid rgba(255,255,255,0.16);' +
      'border-radius:12px;padding:6px;box-shadow:0 10px 28px rgba(0,0,0,0.45);' +
      'font-family:system-ui,-apple-system,sans-serif;font-size:13px;line-height:1.35;';

    menu.addEventListener('click', (e) => e.stopPropagation());

    const streams = collectStreams(videoEl);
    const primaryStream = streams[0] || '';

    function makeItem(label, badge, onClickHandler) {
      const item = document.createElement('button');
      item.type = 'button';
      item.style.cssText =
        'display:flex;align-items:center;justify-content:space-between;width:100%;text-align:left;' +
        'background:transparent;border:0;color:#f9fafb;padding:9px 10px;border-radius:8px;cursor:pointer;';
      const span = document.createElement('span');
      span.textContent = label;
      span.style.cssText = 'overflow:hidden;text-overflow:ellipsis;white-space:nowrap;flex:1;';
      item.appendChild(span);
      if (badge) {
        const b = document.createElement('span');
        b.textContent = badge;
        b.style.cssText =
          'margin-left:8px;font-size:10px;padding:2px 6px;border-radius:4px;' +
          'background:rgba(59,130,246,0.28);color:#93c5fd;flex-shrink:0;';
        item.appendChild(b);
      }
      item.addEventListener('click', (e) => {
        e.stopPropagation();
        e.preventDefault();
        closeMenu();
        onClickHandler();
      });
      return item;
    }

    menu.appendChild(
      makeItem('⚡ 后台直接下载', '', () => {
        flashButtonSuccess(btn);
        window.location.href = buildSchemeUrl('bg', primaryStream, false, videoEl);
      })
    );

    menu.appendChild(
      makeItem('🎛 打开 App 选画质', '', () => {
        window.location.href = buildSchemeUrl('pick', primaryStream, false, videoEl);
      })
    );

    if (streams.length > 0) {
      const divider = document.createElement('div');
      divider.style.cssText = 'height:1px;background:rgba(255,255,255,0.12);margin:4px 6px;';
      menu.appendChild(divider);

      streams.slice(0, 4).forEach((st) => {
        menu.appendChild(
          makeItem(shortName(st), detectStreamType(st), () => {
            flashButtonSuccess(btn);
            window.location.href = buildSchemeUrl('bg', st, true, videoEl);
          })
        );
      });
    }

    backdrop.appendChild(menu);
    root.appendChild(backdrop);
    menuBackdrop = backdrop;
  }

  function createButtonForVideo(videoEl) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.setAttribute('aria-label', '下载视频');
    btn.innerHTML = ICON_DOWNLOAD;
    btn.style.cssText =
      'position:fixed;width:34px;height:34px;border-radius:50%;' +
      'background:rgba(15,23,42,0.72);border:1.5px solid rgba(255,255,255,0.75);' +
      'display:flex;align-items:center;justify-content:center;padding:0;margin:0;' +
      'pointer-events:auto;cursor:pointer;box-shadow:0 2px 10px rgba(0,0,0,0.35);' +
      'touch-action:manipulation;user-select:none;-webkit-user-select:none;';

    let pressTimer = null;
    let longPressTriggered = false;

    const clearTimer = () => {
      if (pressTimer) {
        clearTimeout(pressTimer);
        pressTimer = null;
      }
    };

    btn.addEventListener(
      'pointerdown',
      (e) => {
        e.stopPropagation();
        longPressTriggered = false;
        clearTimer();
        pressTimer = setTimeout(() => {
          longPressTriggered = true;
          openMenuForButton(btn, videoEl);
        }, 450);
      },
      true
    );

    btn.addEventListener(
      'pointerup',
      (e) => {
        e.stopPropagation();
        clearTimer();
      },
      true
    );

    btn.addEventListener(
      'pointercancel',
      (e) => {
        e.stopPropagation();
        clearTimer();
      },
      true
    );

    btn.addEventListener(
      'contextmenu',
      (e) => {
        e.stopPropagation();
        e.preventDefault();
      },
      true
    );

    btn.addEventListener(
      'click',
      (e) => {
        e.stopPropagation();
        e.preventDefault();
        clearTimer();
        if (longPressTriggered) {
          longPressTriggered = false;
          return;
        }
        const streams = collectStreams(videoEl);
        const primaryStream = streams[0] || '';
        flashButtonSuccess(btn);
        window.location.href = buildSchemeUrl('bg', primaryStream, false, videoEl);
      },
      true
    );

    return btn;
  }

  function updateButtons() {
    rafScheduled = false;
    resetIfPageChanged();
    const root = ensureOverlayRoot();
    if (!root) return;

    const videos = document.querySelectorAll('video');
    const seen = new Set();
    const hasStream = sniffed.length > 0;

    for (let i = 0; i < videos.length; i++) {
      const v = videos[i];
      const rect = v.getBoundingClientRect();
      const visible =
        rect.width >= 120 &&
        rect.height >= 120 &&
        rect.bottom > 0 &&
        rect.right > 0 &&
        rect.top < window.innerHeight &&
        rect.left < window.innerWidth;

      if (!visible) continue;
      seen.add(v);

      let btn = videoButtons.get(v);
      if (!btn) {
        btn = createButtonForVideo(v);
        videoButtons.set(v, btn);
        activeEntries.push({ video: v, btn });
      }
      if (btn.parentNode !== root) {
        root.appendChild(btn);
      }

      const top = Math.max(4, Math.min(rect.top + 8, window.innerHeight - 38));
      const left = Math.max(4, Math.min(rect.right - 42, window.innerWidth - 38));
      btn.style.top = `${top}px`;
      btn.style.left = `${left}px`;
      btn.style.display = 'flex';
      btn.style.borderColor =
        hasStream || (v.currentSrc && !v.currentSrc.startsWith('blob:'))
          ? '#3b82f6'
          : 'rgba(255,255,255,0.75)';
    }

    activeEntries = activeEntries.filter((entry) => {
      if (!seen.has(entry.video)) {
        if (entry.btn.parentNode) entry.btn.parentNode.removeChild(entry.btn);
        if (!document.contains(entry.video)) {
          videoButtons.delete(entry.video);
          return false;
        }
        entry.btn.style.display = 'none';
      }
      return true;
    });
  }

  function scheduleUpdate() {
    if (rafScheduled) return;
    rafScheduled = true;
    requestAnimationFrame(updateButtons);
  }

  window.addEventListener('scroll', scheduleUpdate, { passive: true, capture: true });
  window.addEventListener('resize', scheduleUpdate, { passive: true });
  document.addEventListener('fullscreenchange', scheduleUpdate);
  setInterval(scheduleUpdate, 900);
})();
