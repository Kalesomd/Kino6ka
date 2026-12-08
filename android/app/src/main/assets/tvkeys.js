(function () {
  if (window.__tvKeysInstalled) return;
  window.__tvKeysInstalled = true;

  var CONFIG = window.__tvSettings || {};
  var FOCUSABLE = 'a[href],button,input,select,textarea,[tabindex]';
  var STATE_PREFIX = 'tv:state:v1:';
  var STATE_TTL_MS = 6 * 60 * 60 * 1000;
  var TITLE = CONFIG.titleFocus || '#player';
  var TITLE_PAGE = /^\/(films|series|cartoons|animation|documentaries)\//;

  var cueScale = typeof CONFIG.subtitleScale === 'number' ? CONFIG.subtitleScale : 100;
  var saveTimer = 0;
  var titleFocusTimer = 0;

  function isVisible(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var rect = el.getBoundingClientRect();
    if (rect.width < 4 || rect.height < 4) return false;
    var style = window.getComputedStyle(el);
    if (!style) return false;
    return style.visibility !== 'hidden'
      && style.display !== 'none'
      && parseFloat(style.opacity || '1') > 0.05;
  }

  function metrics(el) {
    var rect = el.getBoundingClientRect();
    return {
      left: rect.left,
      top: rect.top,
      right: rect.right,
      bottom: rect.bottom,
      cx: rect.left + rect.width / 2,
      cy: rect.top + rect.height / 2
    };
  }

  function focusables() {
    var nodes = document.querySelectorAll(FOCUSABLE);
    var result = [];
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.tabIndex < 0 || el.disabled) continue;
      if (!isVisible(el)) continue;
      result.push(el);
    }
    return result;
  }

  function pick(direction) {
    var items = focusables();
    if (!items.length) return null;

    var active = document.activeElement;
    if (!active || active === document.body || active === document.documentElement || !isVisible(active)) {
      return items[0];
    }

    var from = metrics(active);
    var dx = direction === 'left' ? -1 : direction === 'right' ? 1 : 0;
    var dy = direction === 'up' ? -1 : direction === 'down' ? 1 : 0;

    var best = null;
    var bestScore = Infinity;

    for (var i = 0; i < items.length; i++) {
      var el = items[i];
      if (el === active) continue;

      var to = metrics(el);
      var ddx = to.cx - from.cx;
      var ddy = to.cy - from.cy;
      var forward = ddx * dx + ddy * dy;
      if (forward < 8) continue;

      var sideways = Math.abs(dx !== 0 ? ddy : ddx);
      var overlaps = dx !== 0
        ? (to.bottom > from.top && to.top < from.bottom)
        : (to.right > from.left && to.left < from.right);
      var score = forward + sideways * (overlaps ? 0.4 : 2.5);

      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }
    return best;
  }

  function scrollFallback(direction) {
    if (direction === 'up' || direction === 'down') {
      window.scrollBy(0, (direction === 'down' ? 1 : -1) * window.innerHeight * 0.6);
    } else {
      window.scrollBy((direction === 'right' ? 1 : -1) * window.innerWidth * 0.6, 0);
    }
  }

  function focusElement(el) {
    try {
      el.focus({ preventScroll: true });
    } catch (e) {
      try { el.focus(); } catch (e2) { /* ignore */ }
    }
  }

  function markDpad() {
    if (document.body && !document.body.classList.contains('tv-dpad')) {
      document.body.classList.add('tv-dpad');
    }
  }

  // Карусель новинок сдвигается не скроллом страницы, а кнопками prev/next.
  // Если фокус уходит на карточку за краем, прокручиваем карусель и
  // возвращаем фокус уже на видимую карточку.
  function revealInCarousel(el) {
    var slider = el && el.closest ? el.closest('.b-newest_slider') : null;
    if (!slider) return false;

    var wrapper = slider.closest('.b-newest_slider_wrapper') || slider;
    var area = wrapper.getBoundingClientRect();
    var rect = el.getBoundingClientRect();
    if (rect.left >= area.left && rect.right <= area.right) return false;

    var arrow = slider.querySelector(rect.left > area.left ? '.cntrl.next' : '.cntrl.prev');
    if (!arrow) return false;

    try { arrow.click(); } catch (e) { return false; }
    window.setTimeout(function () {
      focusElement(el);
    }, 350);
    return true;
  }

  function nav(direction) {
    markDpad();
    window.__tvUserNavigated = true;
    var target = pick(direction);
    if (!target) {
      scrollFallback(direction);
      return false;
    }
    focusElement(target);
    var carouselMoved = revealInCarousel(target);
    if (!carouselMoved) {
      target.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
    }
    return true;
  }

  /* ---------- PlayerJS / video ---------- */

  function findVideo() {
    var videos = document.getElementsByTagName('video');
    var biggest = null;
    var biggestArea = 0;
    var withSource = null;

    for (var i = 0; i < videos.length; i++) {
      var video = videos[i];
      if (!video.paused && video.readyState > 0) return video;

      if (!withSource && (video.currentSrc || video.readyState > 0)) withSource = video;

      var rect = video.getBoundingClientRect();
      var area = rect.width * rect.height;
      if (area > biggestArea) {
        biggestArea = area;
        biggest = video;
      }
    }
    return withSource || biggest || (videos.length ? videos[0] : null);
  }

  function playerApi(command, value) {
    try {
      if (window.CDNPlayer && typeof window.CDNPlayer.api === 'function') {
        window.CDNPlayer.api(command, value);
        return true;
      }
    } catch (e) {
      /* плеер ещё не готов или API изменился — используем <video> */
    }
    return false;
  }

  function playVideo() {
    var video = findVideo();
    if (!video) return false;
    var promise = video.play();
    if (promise && promise.catch) promise.catch(function () {});
    return true;
  }

  function playPlayer() {
    playerApi('play');
    var video = findVideo();
    if (video && video.paused) playVideo();

    // Некоторые версии PlayerJS начинают воспроизведение не сразу.
    window.setTimeout(function () {
      var later = findVideo();
      if (later && later.paused) playVideo();
    }, 400);
    return true;
  }

  function pausePlayer() {
    playerApi('pause');
    var video = findVideo();
    if (video && !video.paused) video.pause();
    return true;
  }

  function seekPlayer(delta) {
    var video = findVideo();
    if (!video) return false;

    var step = typeof delta === 'number' ? delta : (CONFIG.seekStep || 10);
    var target = video.currentTime + step;
    if (isFinite(video.duration)) target = Math.min(video.duration - 0.5, target);
    target = Math.max(0, target);

    playerApi('seek', target);
    try {
      video.currentTime = target;
    } catch (e) {
      return false;
    }
    return true;
  }

  function media(action, value) {
    if (action === 'toggle') {
      var video = findVideo();
      if (!video) return false;
      return video.paused ? playPlayer() : pausePlayer();
    }
    if (action === 'play') return playPlayer();
    if (action === 'pause' || action === 'stop') return pausePlayer();
    if (action === 'seek') return seekPlayer(value);
    return false;
  }

  function playerElement() {
    return document.querySelector(TITLE);
  }

  function isPlayerFocused(el) {
    var player = playerElement();
    return !!player && player === el;
  }

  /* ---------- Состояние для Kotlin ---------- */

  var lastPlaybackState = null;

  function isAnyVideoPlaying() {
    var videos = document.getElementsByTagName('video');
    for (var i = 0; i < videos.length; i++) {
      var video = videos[i];
      if (!video.paused && !video.ended) return true;
    }
    return false;
  }

  function postPlaybackState() {
    if (!window.tvHost || typeof window.tvHost.postMessage !== 'function') return;
    var playing = isAnyVideoPlaying();
    if (playing === lastPlaybackState) return;
    lastPlaybackState = playing;
    try {
      window.tvHost.postMessage(JSON.stringify({ type: 'playback', playing: playing }));
    } catch (e) {
      /* мост недоступен (старый WebView) */
    }
  }

  function focusSearch() {
    var el = document.getElementById('search-field');
    if (!el) return false;
    try { window.scrollTo(0, 0); } catch (e) { /* ignore */ }
    focusElement(el);
    try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { /* ignore */ }
    return true;
  }

  function enhancePlayer() {
    var player = playerElement();
    if (!player) return;
    if (!player.hasAttribute('tabindex')) player.setAttribute('tabindex', '0');
    player.setAttribute('data-tv-player', '1');
  }

  function activate() {
    markDpad();
    var el = document.activeElement;
    if (!el || el === document.body || el === document.documentElement) return 'none';

    if (isPlayerFocused(el)) {
      playPlayer();
      return 'clicked';
    }

    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'input' || tag === 'textarea') {
      // Фокус на поле: Kotlin-сторона покажет экранную клавиатуру.
      return 'editable';
    }
    if (typeof el.click === 'function') {
      el.click();
      return 'clicked';
    }
    return 'none';
  }

  /* ---------- Настройки ---------- */

  function ensureFocusStyle() {
    if (document.getElementById('__tv_focus_style')) return;
    var style = document.createElement('style');
    style.id = '__tv_focus_style';
    style.textContent = 'html body.tv-dpad :focus{outline:3px solid #ff7a1a!important;outline-offset:2px!important;}'
      + 'html body.tv-dpad [data-tv-player]:focus{outline:3px solid #ff7a1a!important;outline-offset:2px!important;}';
    (document.head || document.documentElement).appendChild(style);
  }

  // Тач-цели: фильтры и второстепенные ссылки увеличиваются до удобного
  // для пальца размера. Включается только после первого касания.
  function ensureTouchStyle() {
    if (document.getElementById('__tv_touch_style')) return;
    var style = document.createElement('style');
    style.id = '__tv_touch_style';
    style.textContent = 'body.tv-touch .b-content__main_filters a{padding:16px 12px!important;display:inline-block!important;}'
      + 'body.tv-touch .b-content__main_filters{height:auto!important;line-height:1.3!important;}'
      + 'body.tv-touch .b-tophead__login,body.tv-touch .b-tophead__register_page{padding:8px 6px!important;}'
      + 'body.tv-touch .b-search__submit{min-width:48px!important;height:48px!important;}'
      + 'body.tv-touch .b-newest_slider .cntrl{width:64px!important;}';
    (document.head || document.documentElement).appendChild(style);
  }

  // Режим ввода запоминаем между страницами, чтобы тач-цели не «прыгали»
  // после перехода и не требовали первого касания.
  function restoreInputMode() {
    var touch = null;
    try { touch = localStorage.getItem('tv:touch'); } catch (e) { /* ignore */ }
    if (touch !== '1' || !document.body) return;
    document.body.classList.add('tv-touch');
    ensureTouchStyle();
  }

  function ensureCueStyle() {
    var style = document.getElementById('__tv_cue_style');
    if (!style) {
      style = document.createElement('style');
      style.id = '__tv_cue_style';
      (document.head || document.documentElement).appendChild(style);
    }
    style.textContent = 'video::cue{font-size:' + cueScale + '%!important;}';
  }

  function applySettings(next) {
    if (!next) return;
    if (typeof next.subtitleScale === 'number' && next.subtitleScale > 0) {
      cueScale = next.subtitleScale;
    }
    if (typeof next.titleFocus === 'string' && next.titleFocus) {
      TITLE = next.titleFocus;
    }
    ensureCueStyle();
  }

  /* ---------- Сайт в touch-режиме ---------- */

  // Android WebView сообщает maxTouchPoints > 0, поэтому сайт включает
  // мобильную вёрстку и резервирует 250px сверху под фиксированную шапку.
  // Фактически шапка остаётся в потоке (position: relative) — получается
  // чёрная полоса на треть экрана. Убираем лишний отступ, если шапка не fixed.
  function normalizeLayout() {
    var body = document.body;
    if (!body || !body.classList.contains('is-touch')) return;
    var head = document.getElementById('top-head');
    if (!head) return;
    if (getComputedStyle(head).position === 'fixed') {
      body.style.removeProperty('padding-top');
      return;
    }
    if ((parseFloat(getComputedStyle(body).paddingTop) || 0) > 0) {
      body.style.setProperty('padding-top', '0px', 'important');
    }
  }

  /* ---------- Фокус и прокрутка ---------- */

  function stateKey() {
    return STATE_PREFIX + location.href;
  }

  function escapeId(id) {
    if (window.CSS && CSS.escape) return CSS.escape(id);
    return String(id).replace(/([^\w-])/g, '\\$1');
  }

  function cssPath(el) {
    var parts = [];
    while (el && el.nodeType === 1 && el !== document.documentElement) {
      if (el.id) {
        parts.unshift('#' + escapeId(el.id));
        break;
      }
      var tag = el.tagName.toLowerCase();
      var index = 1;
      for (var sib = el.previousElementSibling; sib; sib = sib.previousElementSibling) {
        if (sib.tagName === el.tagName) index++;
      }
      parts.unshift(tag + ':nth-of-type(' + index + ')');
      el = el.parentElement;
    }
    return parts.length ? parts.join(' > ') : null;
  }

  function describe(el) {
    if (!el || el === document.body || el === document.documentElement) return null;
    if (el.id) return { kind: 'id', id: el.id };
    if (el.tagName === 'A' && el.getAttribute('href')) {
      return {
        kind: 'href',
        href: el.getAttribute('href'),
        text: (el.innerText || '').trim().slice(0, 80)
      };
    }
    var path = cssPath(el);
    return path ? { kind: 'path', path: path } : null;
  }

  function findElement(desc) {
    if (!desc) return null;
    try {
      if (desc.kind === 'id') return document.getElementById(desc.id);
      if (desc.kind === 'href') {
        var links = document.querySelectorAll('a[href]');
        var fallback = null;
        for (var i = 0; i < links.length; i++) {
          var link = links[i];
          if (link.getAttribute('href') !== desc.href) continue;
          if (!fallback) fallback = link;
          if (desc.text && (link.innerText || '').trim().slice(0, 80) === desc.text) return link;
        }
        return fallback;
      }
      if (desc.kind === 'path') return document.querySelector(desc.path);
    } catch (e) {
      /* ignore */
    }
    return null;
  }

  function writeState(state) {
    try {
      sessionStorage.setItem(stateKey(), JSON.stringify(state));
    } catch (e) {
      /* приватный режим / переполнение — не критично */
    }
  }

  function readState() {
    try {
      var raw = sessionStorage.getItem(stateKey());
      if (!raw) return null;
      var state = JSON.parse(raw);
      if (!state || Date.now() - (state.ts || 0) > STATE_TTL_MS) {
        sessionStorage.removeItem(stateKey());
        return null;
      }
      return state;
    } catch (e) {
      return null;
    }
  }

  function saveState(force) {
    try {
      var now = Date.now();
      if (!force && now - lastSaved < 250) return;
      lastSaved = now;
      var state = readState() || {};
      state.y = window.scrollY || 0;
      state.el = describe(document.activeElement) || state.el || null;
      state.ts = now;
      writeState(state);
    } catch (e) {
      /* ignore */
    }
  }

  var lastSaved = 0;

  function scheduleSave() {
    if (saveTimer) return;
    saveTimer = window.setTimeout(function () {
      saveTimer = 0;
      saveState(false);
    }, 300);
  }

  function restoreState() {
    var state = readState();
    if (!state) return false;

    var restore = function () {
      try { window.scrollTo(0, state.y || 0); } catch (e) { /* ignore */ }
      var el = findElement(state.el);
      if (el) {
        focusElement(el);
        try { window.scrollTo(0, state.y || 0); } catch (e) { /* ignore */ }
      }
      enhancePlayer();
    };

    restore();
    window.setTimeout(restore, 150);
    window.setTimeout(restore, 700);
    window.setTimeout(restore, 1600);
    return true;
  }

  function focusTitlePlayer() {
    if (!TITLE_PAGE.test(location.pathname)) return;
    if (titleFocusTimer) return;

    var attempts = 0;
    titleFocusTimer = window.setInterval(function () {
      if (window.__tvUserNavigated) {
        window.clearInterval(titleFocusTimer);
        titleFocusTimer = 0;
        return;
      }
      enhancePlayer();
      var player = playerElement();
      if (player) {
        window.clearInterval(titleFocusTimer);
        titleFocusTimer = 0;
        focusElement(player);
        player.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
        saveState(true);
        return;
      }
      if (++attempts > 20) {
        window.clearInterval(titleFocusTimer);
        titleFocusTimer = 0;
      }
    }, 250);
  }

  /* ---------- События ---------- */

  document.addEventListener('focusin', function () {
    ensureFocusStyle();
    scheduleSave();
  }, true);

  window.addEventListener('scroll', scheduleSave, { passive: true });

  document.addEventListener('touchstart', function () {
    if (!document.body) return;
    try { localStorage.setItem('tv:touch', '1'); } catch (e) { /* ignore */ }
    document.body.classList.remove('tv-dpad');
    document.body.classList.add('tv-touch');
    ensureTouchStyle();
  }, true);

  document.addEventListener('play', postPlaybackState, true);
  document.addEventListener('pause', postPlaybackState, true);
  document.addEventListener('ended', postPlaybackState, true);

  document.addEventListener('click', function (event) {
    var target = event.target;
    var link = target && target.closest ? target.closest('a[href]') : null;
    if (!link) return;
    var href = link.getAttribute('href') || '';
    if (!href || href.charAt(0) === '#' || /^javascript:/i.test(href)) return;
    var state = readState() || {};
    state.y = window.scrollY || 0;
    state.el = describe(link);
    state.ts = Date.now();
    writeState(state);
  }, true);

  window.addEventListener('pagehide', function () { saveState(true); }, true);
  window.addEventListener('beforeunload', function () { saveState(true); });

  window.__tvNav = nav;
  window.__tvActivate = activate;
  window.__tvMedia = media;
  window.__tvApplySettings = applySettings;
  window.__tvFocusSearch = focusSearch;

  ensureFocusStyle();
  ensureTouchStyle();
  restoreInputMode();
  ensureCueStyle();
  enhancePlayer();
  normalizeLayout();
  window.setTimeout(normalizeLayout, 600);
  window.setTimeout(normalizeLayout, 1800);
  if (!restoreState()) {
    focusTitlePlayer();
  }

  window.setInterval(postPlaybackState, 2000);
  window.setTimeout(postPlaybackState, 1200);
})();
