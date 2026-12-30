(function () {
  if (window.__tvKeysInstalled) return;
  window.__tvKeysInstalled = true;

  var CONFIG = window.__tvSettings || {};
  var FOCUSABLE = 'a[href],button,input,select,textarea,[tabindex]';
  var STATE_PREFIX = 'tv:state:v1:';
  var STATE_TTL_MS = 6 * 60 * 60 * 1000;
  var TITLE = CONFIG.titleFocus || '#player';
  var TITLE_PAGE = /^\/(films|series|cartoons|animation|documentaries)\/(?:.*\/)?\d+-[^/]+\.html$/;

  var cueScale = typeof CONFIG.subtitleScale === 'number' ? CONFIG.subtitleScale : 100;
  var subtitleBackground = typeof CONFIG.subtitleBackground === 'string' ? CONFIG.subtitleBackground : 'site';
  var subtitleStyleKey = '';
  var subtitleMenuCache = [];
  var subtitleCollectSeq = 0;
  var activeQualityOp = null;
  var activeTranslatorOp = null;
  var activeSubtitleOp = null;
  var resumeStabilizeCancelled = false;
  var settingsMenuSavedScrollY = null;
  var saveTimer = 0;
  var titleFocusTimer = 0;
  var sleepStopPending = false;
  var sleepStopAt = 0;
  var episodeTransition = {
    active: false, requestId: '', startedAt: 0, cancelReason: '',
    target: null, from: null, mode: '', autoplay: true, confirmedAt: 0
  };
  var mainEndedSignature = '';
  var mainEndedAt = 0;
  var siteNextObserver = null;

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

  function pick(direction, candidates) {
    var items = candidates || focusables();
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

      // Не перескакиваем на элемент далеко за пределами экрана: иначе
      // LEFT с крайней левой карточки каталога уводил фокус в карусель
      // на несколько экранов выше и страница резко прыгала наверх.
      if (dx !== 0 && Math.abs(ddy) > window.innerHeight * 0.85) continue;
      if (dy !== 0 && Math.abs(ddx) > window.innerWidth * 1.5) continue;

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
    markDpad();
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

  function postHostMessage(payload) {
    var text = '';
    try {
      if (payload && typeof payload === 'object' && payload.pageToken === undefined) {
        payload.pageToken = window.__tvPageToken || 0;
      }
      text = JSON.stringify(payload);
    } catch (e) { return; }
    if (window.tvHost && typeof window.tvHost.postMessage === 'function') {
      try {
        window.tvHost.postMessage(text);
        return;
      } catch (e) {
        /* попробуем fallback ниже */
      }
    }
    // WebView < 84 не поддерживает WebMessageListener: используем prompt(),
    // который перехватывает WebChromeClient.onJsPrompt (только для главного
    // документа разрешённого origin, проверка на стороне Kotlin).
    try {
      window.prompt('__tvHost:' + text, '');
    } catch (e) {
      /* ignore */
    }
  }

  // Карусель новинок сдвигается не скроллом страницы, а кнопками prev/next.
  // Если фокус уходит на карточку за краем, прокручиваем карусель и
  // возвращаем фокус уже на видимую карточку. Быстрые очереди D-pad
  // объединяем (debounce), а прокрутку повторяем шагами, пока выбранная
  // карточка не окажется в видимой области — иначе фокус застревал за краем.
  var carouselReveal = { el: null, slider: null, timer: 0, runTimer: 0, steps: 0 };

  function revealInCarousel(el) {
    var slider = el && el.closest ? el.closest('.b-newest_slider') : null;
    if (!slider) return false;

    var wrapper = slider.closest('.b-newest_slider_wrapper') || slider;
    var area = wrapper.getBoundingClientRect();
    var rect = el.getBoundingClientRect();
    if (rect.left >= area.left && rect.right <= area.right) return false;

    carouselReveal.el = el;
    carouselReveal.slider = slider;
    if (carouselReveal.timer) window.clearTimeout(carouselReveal.timer);
    if (carouselReveal.runTimer) {
      window.clearTimeout(carouselReveal.runTimer);
      carouselReveal.runTimer = 0;
    }
    carouselReveal.steps = 0;
    carouselReveal.timer = window.setTimeout(function () {
      carouselReveal.timer = 0;
      runCarouselReveal();
    }, 90);
    return true;
  }

  function runCarouselReveal() {
    var el = carouselReveal.el;
    var slider = carouselReveal.slider;
    if (!slider) return;
    if (!el || !el.isConnected) return;
    var wrapper = slider.closest('.b-newest_slider_wrapper') || slider;
    var area = wrapper.getBoundingClientRect();
    var rect = el.getBoundingClientRect();
    if (rect.left >= area.left && rect.right <= area.right) {
      focusElement(el);
      return;
    }
    if (carouselReveal.steps >= 12) {
      focusElement(el);
      return;
    }
    var arrow = slider.querySelector(rect.left > area.left ? '.cntrl.next' : '.cntrl.prev');
    if (!arrow) {
      focusElement(el);
      return;
    }
    try { arrow.click(); } catch (e) {
      focusElement(el);
      return;
    }
    carouselReveal.steps++;
    carouselReveal.runTimer = window.setTimeout(function () {
      carouselReveal.runTimer = 0;
      runCarouselReveal();
    }, 320);
  }

  // Ближайший фокусируемый элемент страницы ниже плеера (переводы, серии,
  // описание) — нужен, чтобы фокус не запирался в цикле плеер↔меню.
  function pickBelowPlayer(player) {
    if (!player) return null;
    var pr = player.getBoundingClientRect();
    var centerY = pr.top + pr.height / 2;
    var centerX = pr.left + pr.width / 2;
    var items = focusables();
    var best = null;
    var bestScore = Infinity;
    for (var i = 0; i < items.length; i++) {
      var el = items[i];
      if (el === player || player.contains(el)) continue;
      var m = metrics(el);
      var forward = m.cy - centerY;
      if (forward < 8) continue;
      var score = forward + Math.abs(m.cx - centerX) * 0.5;
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }
    return best;
  }

  function focusFirstVisibleControl(player) {
    var items = controlItems();
    for (var i = 0; i < items.length; i++) {
      if (items[i].getAttribute && items[i].getAttribute('data-tv-playbtn') &&
          isVisible(items[i])) return items[i];
    }
    for (var j = 0; j < items.length; j++) {
      if (isVisible(items[j])) return items[j];
    }
    return null;
  }

  var navSeq = 0;

  /* Макро-зоны страницы фильма: логотип ↔ кнопки под обложкой ↔ описание
     целиком ↔ плеер. ←/→ ходят по этому кольцу, остальные направления —
     обычная пространственная навигация внутри зон. */
  function descLinks(box) {
    var out = [];
    if (!box) return out;
    var nodes = box.querySelectorAll('a[href]');
    for (var i = 0; i < nodes.length; i++) {
      if (isVisible(nodes[i])) out.push(nodes[i]);
    }
    return out;
  }

  // Стоп описания: блок с синопсисом; если его нет — таблица информации.
  function descStopEl() {
    return document.querySelector('.b-post__description') ||
      document.querySelector('.b-post__info');
  }

  function macroZoneOf(active) {
    if (!active || active === document.body || active === document.documentElement) return null;
    if (active.getAttribute && active.getAttribute('data-tv-control')) return null;
    var player = playerElement();
    if (player && (active === player || player.contains(active))) return null;
    var descBox = descStopEl();
    if (descBox && (active === descBox || descBox.contains(active))) return 'desc';
    var posterBox = document.querySelector('.b-post__infotable_left');
    if (posterBox && (active === posterBox || posterBox.contains(active))) return 'poster';
    if (active.classList && active.classList.contains('b-tophead__logo')) return 'logo';
    return null;
  }

  function trailerRep() {
    var box = document.querySelector('.b-post__infotable_left');
    if (!box) return null;
    var nodes = box.querySelectorAll('a[href],button');
    for (var i = 0; i < nodes.length; i++) {
      if ((nodes[i].innerText || '').indexOf('трейлер') >= 0) return nodes[i];
    }
    return nodes.length ? nodes[0] : null;
  }

  function focusMacroZone(name) {
    var rep = null;
    if (name === 'logo') rep = document.querySelector('.b-tophead__logo');
    else if (name === 'poster') rep = trailerRep();
    else if (name === 'desc') rep = descStopEl();
    else if (name === 'player') rep = playerElement();
    if (!rep) return false;
    focusElement(rep);
    try { rep.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' }); } catch (e) { /* ignore */ }
    return true;
  }

  function nav(direction) {
    markDpad();
    window.__tvUserNavigated = true;
    navSeq++;
    enhanceTitleControls();

    var active = document.activeElement;
    var player = playerElement();
    if (player && active === player) {
      if (direction === 'left' || direction === 'right') {
        wakePlayerControls();
        var step = CONFIG.seekStep || 10;
        media('seek', direction === 'right' ? step : -step);
        return true;
      }
      // UP с плеера НЕ ведёт сразу в иконку меню: над плеером лежат
      // переводы и описание, и именно туда должен идти фокус.
      // Иконка меню достигается продолжением UP уже на самом верху
      // страницы (см. atTop ниже) или клавишей MENU.
      if (direction === 'down') {
        try { player.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { /* ignore */ }
        wakePlayerControls();
        // На медленных приставках панель появляется не сразу: повторяем
        // попытку фокуса, пока панель не станет видимой. Если так и не
        // появилась — уходим к контенту ниже, а не запираем фокус в плеере.
        var mySeq = navSeq;
        var attempts = 0;
        var tryFocusPanel = function () {
          if (mySeq !== navSeq) return;
          wakePlayerControls();
          enhancePlayerControls();
          var first = focusFirstVisibleControl(player);
          if (first) {
            focusElement(first);
            try { first.scrollIntoView({ block: 'nearest', inline: 'nearest' }); } catch (e) { /* ignore */ }
            return;
          }
          attempts++;
          if (attempts <= 12) {
            window.setTimeout(tryFocusPanel, 150);
            return;
          }
          var below = pickBelowPlayer(player);
          if (below) {
            focusElement(below);
            try { below.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { /* ignore */ }
          }
        };
        window.setTimeout(tryFocusPanel, 200);
        return true;
      }
    }

    // Макро-кольцо страницы фильма: ←/→ между зонами логотип → кнопки под
    // обложкой → описание целиком → плеер; влево от логотипа — иконка меню.
    if (TITLE_PAGE.test(location.pathname) && (direction === 'left' || direction === 'right')) {
      var zone = macroZoneOf(active);
      if (zone === 'logo') {
        if (direction === 'right') {
          if (focusMacroZone('poster')) return true;
        } else {
          window.__tvLastFocus = active;
          postHostMessage({ type: 'focusMenu' });
          return true;
        }
      } else if (zone === 'poster') {
        if (direction === 'right') {
          if (focusMacroZone('desc')) return true;
        } else if (focusMacroZone('logo')) {
          return true;
        }
      } else if (zone === 'desc') {
        if (direction === 'right') {
          if (focusMacroZone('player')) return true;
        } else if (focusMacroZone('poster')) {
          return true;
        }
      }
    }

    // Вверх с самого верха — нативная иконка меню (пульты без кнопки настроек).
    if (direction === 'up') {
      var activeRect = active && active.getBoundingClientRect ? active.getBoundingClientRect() : null;
      var atTop = !active || active === document.body || active === document.documentElement ||
        (activeRect && activeRect.top <= 4 && (window.scrollY || 0) <= 4);
      if (atTop) {
        window.__tvLastFocus = active;
        postHostMessage({ type: 'focusMenu' });
        return true;
      }
    }

    var activeControl = active && active.getAttribute && active.getAttribute('data-tv-control');

    // Шкала перемотки и громкость: ←/→ меняют значение на месте.
    if (activeControl && (direction === 'left' || direction === 'right')) {
      if (active.getAttribute('data-tv-seek')) {
        wakePlayerControls();
        var stepOnSeek = CONFIG.seekStep || 10;
        media('seek', direction === 'right' ? stepOnSeek : -stepOnSeek);
        return true;
      }
      if (active.getAttribute('data-tv-volume')) {
        wakePlayerControls();
        changeVolume(direction === 'right' ? 5 : -5);
        return true;
      }
    }

    // С горизонтальной шкалы перемотки вниз — к громкости и настройкам,
    // вверх — обратно на плеер.
    if (activeControl && active.getAttribute('data-tv-seek') && direction === 'down') {
      var seekRect = active.getBoundingClientRect();
      var nextControl = null;
      var nextLeft = 0;
      var seekItems = controlItems();
      for (var si = 0; si < seekItems.length; si++) {
        var sr = seekItems[si].getBoundingClientRect();
        if (sr.left <= seekRect.right - 8) continue;
        if (Math.abs((sr.top + sr.height / 2) - (seekRect.top + seekRect.height / 2)) > 80) continue;
        if (!nextControl || sr.left < nextLeft) {
          nextControl = seekItems[si];
          nextLeft = sr.left;
        }
      }
      focusElement(nextControl || pickBelowPlayer(player) || player);
      return true;
    }
    if (activeControl && active.getAttribute('data-tv-seek') && direction === 'up') {
      focusElement(player);
      return true;
    }

    // С громкости вверх — на плеер, вниз — к следующей кнопке справа
    // (субтитры/настройки), чтобы не застрять на регулировке.
    if (activeControl && active.getAttribute('data-tv-volume') &&
        (direction === 'up' || direction === 'down')) {
      if (direction === 'up') {
        focusElement(player);
        return true;
      }
      var volRect = active.getBoundingClientRect();
      var afterVolume = null;
      var afterLeft = 0;
      var volItems = controlItems();
      for (var vi = 0; vi < volItems.length; vi++) {
        if (volItems[vi].getAttribute('data-tv-volume')) continue;
        var vr = volItems[vi].getBoundingClientRect();
        if (vr.left <= volRect.right - 4) continue;
        if (Math.abs((vr.top + vr.height / 2) - (volRect.top + volRect.height / 2)) > 80) continue;
        if (!afterVolume || vr.left < afterLeft) {
          afterVolume = volItems[vi];
          afterLeft = vr.left;
        }
      }
      focusElement(afterVolume || pickBelowPlayer(player) || player);
      return true;
    }

    // Во время видео ←/→ перематывают, если фокус не на панели/меню плеера.
    if ((direction === 'left' || direction === 'right') && !activeControl && isAnyVideoPlaying()) {
      wakePlayerControls();
      var seekStep = CONFIG.seekStep || 10;
      media('seek', direction === 'right' ? seekStep : -seekStep);
      return true;
    }

    // Внутри описания (после OK на блоке целиком): ↑/↓ ходят по ссылкам
    // внутри блока по порядку, выход вверх — обратно на блок, вниз с
    // последней ссылки — обычная пространственная навигация дальше.
    var descBoxNow = descStopEl();
    if (descBoxNow && active && active !== descBoxNow && descBoxNow.contains(active)) {
      var linksNow = descLinks(descBoxNow);
      var idxNow = linksNow.indexOf(active);
      if (idxNow >= 0) {
        if (direction === 'down' && idxNow < linksNow.length - 1) {
          focusElement(linksNow[idxNow + 1]);
          return true;
        }
        if (direction === 'up' && idxNow > 0) {
          focusElement(linksNow[idxNow - 1]);
          return true;
        }
        if (direction === 'up' && idxNow === 0) {
          focusElement(descBoxNow);
          return true;
        }
      }
    }

    var target;
    if (activeControl) {
      // С панели управления вверх — обратно на плеер (там ←/→ перематывают).
      if (direction === 'up') {
        var playerRect = player.getBoundingClientRect();
        var controlRect = active.getBoundingClientRect();
        var hasText = (active.innerText || '').trim().length > 0;
        if (!hasText && controlRect.top > playerRect.top + playerRect.height * 0.55) {
          focusElement(player);
          return true;
        }
      }
      target = pick(direction, controlItems());
      if (!target) {
        // Ниже панели управления фокус уходит к контенту под плеером
        // (переводы, описание), иначе он заперт в цикле плеер↔меню.
        if (direction === 'down') {
          var belowPanel = pickBelowPlayer(player);
          if (belowPanel) {
            focusElement(belowPanel);
            try {
              belowPanel.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
            } catch (e) { /* ignore */ }
            return true;
          }
          // На краях панели (playbtn/fullscreen) внизу фокусировать нечего —
          // возвращаем фокус на плеер, чтобы не оставлять «мёртвый» DOWN.
          focusElement(player);
          return true;
        }
        return false;
      }
    } else {
      target = pick(direction);
    }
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
    var playing = null;
    var playingArea = 0;
    var withSource = null;
    var sourceArea = 0;

    for (var i = 0; i < videos.length; i++) {
      var video = videos[i];
      var rect = video.getBoundingClientRect();
      var area = rect.width * rect.height;

      if (!video.paused && video.readyState > 0 && area > playingArea) {
        playing = video;
        playingArea = area;
      }
      if ((video.currentSrc || video.readyState > 0) && area >= sourceArea) {
        withSource = video;
        sourceArea = area;
      }
    }
    if (playing) return playing;
    if (withSource) return withSource;
    return videos.length ? videos[0] : null;
  }

  function mainVideoElement() {
    if (!TITLE_PAGE.test(location.pathname)) return null;
    var selector = (RESUME && RESUME.video) ? RESUME.video : '#cdnplayer video';
    var video = null;
    try { video = document.querySelector(selector); } catch (e) { video = null; }
    if (video) return video;
    var root = document.querySelector('#cdnplayer') || document.querySelector('#player');
    if (root) {
      video = root.querySelector('video');
      if (video) return video;
    }
    return null;
  }

  function isMainVideoTarget(el) {
    if (!el || String(el.tagName || '').toLowerCase() !== 'video') return false;
    if (!TITLE_PAGE.test(location.pathname)) return false;
    var main = mainVideoElement();
    return !!main && el === main;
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
    if (sleepStopPending) return false;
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
    return seekTo(target);
  }

  function media(action, value) {
    if (action === 'toggle') {
      var video = findVideo();
      if (!video) return false;
      if (sleepStopPending) sleepStopPending = false;
      return video.paused ? playPlayer() : pausePlayer();
    }
    if (action === 'play') {
      sleepStopPending = false;
      return playPlayer();
    }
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

  /* ---------- Панель управления плеером ---------- */

  function activePlayerRoot() {
    return document.fullscreenElement || playerElement();
  }

  function wakePlayerControls() {
    var player = activePlayerRoot();
    if (!player) return;
    var rect = player.getBoundingClientRect();
    wakePlayerControlsAt(rect.left + rect.width / 2, rect.top + rect.height / 2);
  }

  function wakePlayerControlsAt(x, y) {
    var player = activePlayerRoot();
    if (!player) return;
    markTimelineDot(player);
    var point = document.elementFromPoint(x, y) || player;
    var targets = [document, window, player, point];
    for (var i = 0; i < targets.length; i++) {
      var target = targets[i];
      if (!target || !target.dispatchEvent) continue;
      for (var j = 0; j < 2; j++) {
        try {
          target.dispatchEvent(new MouseEvent(j === 0 ? 'mouseover' : 'mousemove', {
            bubbles: true,
            cancelable: true,
            view: window,
            clientX: x,
            clientY: y,
            screenX: x,
            screenY: y
          }));
        } catch (e) {
          /* ignore */
        }
      }
    }
  }

  // Наведение курсора на таймлайн/нижнюю панель плеера раскрывает скрытые
  // контролы PlayerJS. Координаты приходят из Kotlin долями экрана.
  function cursorHover(fx, fy) {
    var player = activePlayerRoot();
    if (!player) return false;
    var rect = player.getBoundingClientRect();
    if (rect.width < 50 || rect.height < 50) return false;
    var x = (Number(fx) || 0) * window.innerWidth;
    var y = (Number(fy) || 0) * window.innerHeight;
    if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return false;
    if (y < rect.top + rect.height * 0.68) return false;
    wakePlayerControlsAt(x, y);
    return true;
  }

  // В полноэкранном режиме по бездействию скрываем все элементы плеера
  // (контролы PlayerJS, таймлайн, бейдж времени, центральную кнопку), кроме
  // самого видео/iframe. Движение курсора снимает класс и раскрывает панель.
  function setFullscreenUiHidden(hidden) {
    var html = document.documentElement;
    var oldRoots = document.querySelectorAll('.tv-fs-root');
    for (var i = 0; i < oldRoots.length; i++) {
      oldRoots[i].classList.remove('tv-fs-root');
      var keeps = oldRoots[i].querySelectorAll('.tv-fs-keep');
      for (var j = 0; j < keeps.length; j++) keeps[j].classList.remove('tv-fs-keep');
    }
    if (!hidden) {
      if (html) html.classList.remove('tv-fs-idle');
      return;
    }
    var root = document.fullscreenElement || document.querySelector('#oframecdnplayer');
    if (!root) {
      if (html) html.classList.remove('tv-fs-idle');
      return;
    }
    root.classList.add('tv-fs-root');
    var video = document.querySelector('video');
    var kids = root.children;
    for (var k = 0; k < kids.length; k++) {
      var child = kids[k];
      var tag = (child.tagName || '').toUpperCase();
      var keep = tag === 'STYLE' || tag === 'SCRIPT' || child.id === 'pjsfrrscdnplayer' ||
        (video && (child === video || (child.contains && child.contains(video))));
      if (keep) child.classList.add('tv-fs-keep');
    }
    if (html) html.classList.add('tv-fs-idle');
  }

  // Движение курсора в fullscreen: показываем все элементы и раскрываем
  // контролы PlayerJS в точке курсора.
  function fullscreenWake(fx, fy) {
    // Полную очистку корней делаем только при реальном снятии скрытия:
    // при периодическом пробуждении контролов лишние обходы DOM не нужны.
    var html = document.documentElement;
    if (html && html.classList.contains('tv-fs-idle')) setFullscreenUiHidden(false);
    var x = (Number(fx) || 0.5) * window.innerWidth;
    var y = (Number(fy) || 0.5) * window.innerHeight;
    wakePlayerControlsAt(x, y);
    return true;
  }

  // PlayerJS не даёт классов кнопкам, поэтому находим кликабельные элементы
  // по курсору и размеру и делаем их доступными для D-pad.
  function enhancePlayerControls() {
    var player = playerElement();
    if (!player) return;

    var staleHits = player.querySelectorAll('[data-tv-gear-hit],[data-tv-cc-hit]');
    for (var h = 0; h < staleHits.length; h++) {
      staleHits[h].removeAttribute('data-tv-gear-hit');
      staleHits[h].removeAttribute('data-tv-cc-hit');
    }
    var playerRect = player.getBoundingClientRect();
    var nodes = player.getElementsByTagName('*');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control')) continue;
      if (el.tagName === 'VIDEO' || el.tagName === 'IFRAME' || el.tagName === 'STYLE') continue;

      var rect = el.getBoundingClientRect();
      // Шкалу перемотки делаем фокусируемой: на ней ←/→ перематывают.
      if (rect.width > 200 && rect.height >= 6 && rect.height < 24) {
        var seekCursor = '';
        try { seekCursor = window.getComputedStyle(el).cursor; } catch (e) { seekCursor = ''; }
        if (seekCursor === 'pointer') {
          el.setAttribute('tabindex', '0');
          el.setAttribute('data-tv-control', '1');
          el.setAttribute('data-tv-seek', '1');
          continue;
        }
      }
      if (rect.width < 16 || rect.height < 16) continue;

      var cursor = '';
      try { cursor = window.getComputedStyle(el).cursor; } catch (e) { continue; }
      if (cursor !== 'pointer') continue;

      var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (/premium|премиум/i.test(text)) continue;
      // Внутри уже размеченного пункта меню отдельные подписи не нужны.
      if (el.closest && el.closest('[data-tv-control]')) continue;

      el.setAttribute('tabindex', '0');
      el.setAttribute('data-tv-control', '1');
    }

    markFullscreenControl(player, playerRect);
    markCcControl(player, playerRect);
    markVolumeControls(player, playerRect);
    markPlayButton(player, playerRect);
    centerPlayBackground(player);
    markTimeElements(player, playerRect);
    markTimelineDot(player);
    updateTimeBadge();
    updateCenterPlay();
  }

  function markFullscreenControl(player, playerRect) {
    var best = null;
    var nodes = player.getElementsByTagName('*');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control') !== '1') continue;
      var rect = el.getBoundingClientRect();
      if (rect.top < playerRect.top + playerRect.height * 0.6) continue;
      if (rect.width > 60 || rect.height > 60) continue;
      if (rect.left < playerRect.right - 80) continue;
      if ((el.innerText || '').trim()) continue;
      if (!best || rect.left > best.left) best = { el: el, left: rect.left };
    }
    if (best) {
      best.el.setAttribute('data-tv-fullscreen', '1');
      markGearControl(player, playerRect, best.el);
    }
  }

  function markGearControl(player, playerRect, fullscreenEl) {
    var fsRect = fullscreenEl.getBoundingClientRect();
    var nodes = player.getElementsByTagName('*');
    var gear = null;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control') !== '1') continue;
      if (el === fullscreenEl) continue;
      var rect = el.getBoundingClientRect();
      if (rect.top < playerRect.top + playerRect.height * 0.6) continue;
      if (rect.width > 60 || rect.height > 60) continue;
      if (rect.left >= fsRect.left) continue;
      if ((el.innerText || '').trim()) continue;
      if (!gear || rect.left > gear.rect.left) gear = { el: el, rect: rect };
    }
    if (gear) {
      gear.el.setAttribute('data-tv-gear', '1');
      markTouchOverlay(gear.el, 'gear');
    }
  }

  // Иконки PlayerJS (шестерёнка/CC) — отдельные overlay-элементы поверх
  // кликабельного контрола. Тап попадает в overlay, а не в контрол, и
  // closest('[data-tv-gear]') не срабатывает — помечаем верхний элемент
  // под центром контрола, чтобы касание открывало нативное меню.
  function markTouchOverlay(control, kind) {
    if (!control || !document.elementFromPoint) return;
    var rect = control.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) return;
    var hit = null;
    try {
      hit = document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2);
    } catch (e) {
      return;
    }
    if (!hit || hit === control || control.contains(hit)) return;
    if (hit.closest && hit.closest('#player')) {
      hit.setAttribute('data-tv-' + kind + '-hit', '1');
    }
  }

  // Громкость PlayerJS — динамик и индикатор уровня; помечаем их,
  // чтобы ←/→ меняли уровень, а OK выключал/включал звук.
  // Берём именно группу сразу после шкалы перемотки, не задевая субтитры.
  function markVolumeControls(player, playerRect) {
    var seek = player.querySelector('[data-tv-seek]');
    if (!seek) return;
    var stale = player.querySelectorAll('[data-tv-volume]');
    for (var k = 0; k < stale.length; k++) stale[k].removeAttribute('data-tv-volume');
    var seekRect = seek.getBoundingClientRect();
    var nodes = player.getElementsByTagName('*');
    var items = [];
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control') !== '1') continue;
      if (el.getAttribute('data-tv-volume')) continue;
      if (el.getAttribute('data-tv-gear') || el.getAttribute('data-tv-fullscreen') ||
          el.getAttribute('data-tv-cc')) continue;
      var rect = el.getBoundingClientRect();
      if (rect.width < 8 || rect.width > 60 || rect.height > 60) continue;
      if (rect.top < playerRect.top + playerRect.height * 0.6) continue;
      if ((el.innerText || '').trim()) continue;
      if (rect.left <= seekRect.right - 4) continue;
      // Иконку субтитров (CC) в громкость не берём — у неё свой диалог.
      if (el.querySelector && el.querySelector('[class*="cc"]')) continue;
      items.push({ el: el, rect: rect });
    }
    items.sort(function (a, b) { return a.rect.left - b.rect.left; });
    var prevRight = seekRect.right;
    for (var j = 0; j < items.length; j++) {
      if (items[j].rect.left - prevRight > 30) break;
      items[j].el.setAttribute('data-tv-volume', '1');
      prevRight = items[j].rect.right;
    }
  }

  // Субтитры (CC): у PlayerJS иконка cc — соседний оверлей рядом
  // с кликабельным контролом. Находим контрол, накрывающий центр иконки.
  // Меню субтитров на маленьких экранах обрезается контейнером плеера,
  // поэтому выбор дорожки делаем нативным диалогом (subtitlesMenu).
  function markCcControl(player, playerRect) {
    var stale = player.querySelectorAll('[data-tv-cc],[data-tv-cc-hit]');
    for (var s = 0; s < stale.length; s++) {
      stale[s].removeAttribute('data-tv-cc');
      stale[s].removeAttribute('data-tv-cc-hit');
    }
    // PlayerJS рисует CC как #cdnplayer_control_cc_icon0 / _bg поверх
    // нулевого по размеру #cdnplayer_control_cc; старый поиск [class*="cc_icon"]
    // не находил кнопку на актуальной вёрстке.
    var icons = player.querySelectorAll('[id*="control_cc_icon"],[id*="control_cc_bg"],[class*="cc_icon"]');
    var chosen = null;
    for (var i = 0; i < icons.length; i++) {
      var ir = icons[i].getBoundingClientRect();
      if (ir.width < 3 || ir.height < 3) continue;
      var ix = ir.left + ir.width / 2;
      var iy = ir.top + ir.height / 2;
      if (iy < playerRect.top + playerRect.height * 0.6) continue;
      chosen = { el: icons[i], x: ix, y: iy };
      break;
    }
    if (!chosen) return;
    var ctrl = null;
    var ctrls = player.querySelectorAll('[data-tv-control]');
    for (var j = 0; j < ctrls.length; j++) {
      var el = ctrls[j];
      if (el.getAttribute('data-tv-gear') || el.getAttribute('data-tv-fullscreen') ||
          el.getAttribute('data-tv-seek')) continue;
      var r = el.getBoundingClientRect();
      if (chosen.x >= r.left && chosen.x <= r.right && chosen.y >= r.top && chosen.y <= r.bottom) {
        ctrl = el;
        break;
      }
    }
    if (ctrl) {
      ctrl.setAttribute('data-tv-cc', '1');
      markTouchOverlay(ctrl, 'cc');
    }
    var hit = null;
    try { hit = document.elementFromPoint(chosen.x, chosen.y); } catch (e) { hit = null; }
    if (hit && hit.closest && hit.closest('#player')) {
      if (hit.getAttribute('data-tv-gear') === '1') hit.removeAttribute('data-tv-gear');
      if (!ctrl || hit !== ctrl) hit.setAttribute('data-tv-cc-hit', '1');
    }
  }

  // Кнопка play слева внизу — помечаем для увеличенной зоны касания.
  function markPlayButton(player, playerRect) {
    var nodes = player.getElementsByTagName('*');
    var best = null;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control') !== '1') continue;
      if (el.getAttribute('data-tv-seek') || el.getAttribute('data-tv-volume') ||
          el.getAttribute('data-tv-gear') || el.getAttribute('data-tv-fullscreen') ||
          el.getAttribute('data-tv-cc')) continue;
      var rect = el.getBoundingClientRect();
      if (rect.width < 8 || rect.width > 60 || rect.height > 60) continue;
      if (rect.top < playerRect.top + playerRect.height * 0.6) continue;
      if ((el.innerText || '').trim()) continue;
      if (!best || rect.left < best.left) best = { el: el, left: rect.left };
    }
    if (best) best.el.setAttribute('data-tv-playbtn', '1');
  }

  // Фоновая подложка кнопки play у PlayerJS смещена относительно самой
  // кнопки (иконка визуально не по центру подложки). Сдвигаем подложку
  // так, чтобы её центр совпал с центром кнопки.
  function centerPlayBackground(player) {
    var btn = player.querySelector('[data-tv-playbtn]');
    if (!btn) return;
    var br = btn.getBoundingClientRect();
    if (br.width < 5) return;
    var bcx = br.left + br.width / 2;
    var bcy = br.top + br.height / 2;
    var nodes = player.getElementsByTagName('*');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el === btn || btn.contains(el) || el.contains(btn)) continue;
      var r = el.getBoundingClientRect();
      if (r.width < 40 || r.width >= 120 || r.height < 20 || r.height > 60) continue;
      if (r.left < br.left - 12 || r.left > br.left + 34) continue;
      if (r.right < br.right || r.top > br.bottom || r.bottom < br.top) continue;
      var bg = '';
      try { bg = window.getComputedStyle(el).backgroundColor; } catch (e) { continue; }
      if (bg.indexOf('23, 35, 34') === -1) continue;
      var dx = bcx - (r.left + r.width / 2);
      var dy = bcy - (r.top + r.height / 2);
      if (Math.abs(dx) <= 1 && Math.abs(dy) <= 1) return;
      var left = parseFloat(el.style.left);
      var top = parseFloat(el.style.top);
      if (isFinite(left)) el.style.left = (left + dx) + 'px';
      if (isFinite(top)) el.style.top = (top + dy) + 'px';
      return;
    }
  }

  // PlayerJS рисует текущее время и длительность двумя absolute-блоками,
  // которые на узком плеере накладываются друг на друга. Прячем их
  // и показываем одно аккуратное время в углу.
  // PlayerJS ставит левый край 20-пиксельной точки текущей позиции
  // (svg-эллипс) ровно на конец линии прогресса, не вычитая половину её
  // ширины — точка визуально съезжает вправо от конца синей линии.
  // Помечаем точку и сдвигаем её CSS-ом на -10px, чтобы центр эллипса
  // совпадал с концом линии на любой позиции и при перемотке.
  function markTimelineDot(player) {
    if (!player || player.querySelector('[data-tv-timeline-dot]')) return;
    var nodes = player.getElementsByTagName('pjsdiv');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-timeline-dot')) continue;
      var style = el.getAttribute('style') || '';
      if (style.indexOf('pointer-events: none') === -1) continue;
      if (style.indexOf('top: -10px') === -1) continue;
      if (style.indexOf('height: 20px') === -1 || style.indexOf('width: 20px') === -1) continue;
      if (!el.children || el.children.length !== 1) continue;
      var child = el.children[0];
      if ((child.tagName || '').toLowerCase() !== 'svg') continue;
      var ellipses = child.getElementsByTagName('ellipse');
      if (!ellipses || !ellipses.length) continue;
      el.setAttribute('data-tv-timeline-dot', '1');
    }
  }

  function markTimeElements(player, playerRect) {
    var nodes = player.getElementsByTagName('*');
    var re = /^\/?\s*\d{1,2}:\d{2}(:\d{2})?$/;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-time')) continue;
      if (el.getAttribute('data-tv-control')) continue;
      var rect = el.getBoundingClientRect();
      if (rect.top < playerRect.top + playerRect.height * 0.75) continue;
      if (rect.width < 4 || rect.height < 4) continue;
      var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (!re.test(text)) continue;
      el.setAttribute('data-tv-time', '1');
    }
  }

  function formatClock(seconds) {
    var total = Math.max(0, Math.round(Number(seconds) || 0));
    var h = Math.floor(total / 3600);
    var m = Math.floor((total % 3600) / 60);
    var s = total % 60;
    var pad = function (v) { return v < 10 ? '0' + v : '' + v; };
    if (h > 0) return h + ':' + pad(m) + ':' + pad(s);
    return m + ':' + pad(s);
  }

  function timeBadgeHost() {
    var player = playerElement();
    if (!player) return null;
    return player.querySelector('#oframecdnplayer') ||
      player.querySelector('.b-player__container_cdn') ||
      player;
  }

  function ensureTimeBadge() {
    var host = timeBadgeHost();
    if (!host) return null;
    var badge = document.getElementById('tv-time-badge');
    if (badge && badge.parentElement === host) return badge;
    if (badge && badge.parentElement) badge.parentElement.removeChild(badge);
    badge = document.createElement('div');
    badge.id = 'tv-time-badge';
    badge.className = 'tv-show';
    badge.style.cssText = 'position:absolute;right:8px;bottom:48px;z-index:2147483000;' +
      'background:rgba(0,0,0,.6);color:#fff;font:13px/1.4 sans-serif;padding:2px 8px;' +
      'border-radius:4px;pointer-events:none;display:none;white-space:nowrap;';
    host.appendChild(badge);
    return badge;
  }

  var lastTimeMark = 0;

  function updateTimeBadge() {
    var badge = ensureTimeBadge();
    if (!badge) return;
    var video = findVideo();
    if (!video) {
      badge.style.display = 'none';
      return;
    }
    var duration = (isFinite(video.duration) && video.duration > 0)
      ? formatClock(video.duration)
      : '--:--';
    badge.textContent = formatClock(video.currentTime) + ' / ' + duration;
    badge.style.display = 'block';
    // Точку позиции PlayerJS может пересоздать при смене качества/источника:
    // проверяем часто (при наличии пометки querySelector сразу возвращает её).
    var dotPlayer = playerElement();
    if (dotPlayer) markTimelineDot(dotPlayer);
    // Периодически обновляем пометки: PlayerJS перерисовывает время,
    // а на тач-устройствах enhance вызывается реже.
    if (Date.now() - lastTimeMark > 1500) {
      lastTimeMark = Date.now();
      var player = playerElement();
      if (player) markTimeElements(player, player.getBoundingClientRect());
    }
  }

  // Большая центральная кнопка «play» с тёмной подложкой — одинаково
  // на всех разрешениях и без смещения, как у синего оверлея PlayerJS.
  function ensureCenterPlay() {
    var host = timeBadgeHost();
    if (!host) return null;
    var el = document.getElementById('tv-center-play');
    if (el && el.parentElement === host) return el;
    if (el && el.parentElement) el.parentElement.removeChild(el);
    el = document.createElement('div');
    el.id = 'tv-center-play';
    el.className = 'tv-show';
    el.style.cssText = 'position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);' +
      'width:72px;height:72px;border-radius:50%;background:rgba(0,0,0,.62);' +
      'box-shadow:0 0 0 2px rgba(255,255,255,.12) inset;' +
      'z-index:2147482000;pointer-events:none;display:none;';
    el.innerHTML = '<div style="position:absolute;left:50%;top:50%;' +
      'transform:translate(-36%,-50%);width:0;height:0;' +
      'border-top:12px solid transparent;border-bottom:12px solid transparent;' +
      'border-left:20px solid #fff;"></div>';
    host.appendChild(el);
    return el;
  }

  function markCenterPlayButton(player) {
    var playerRect = player.getBoundingClientRect();
    var cx = playerRect.left + playerRect.width / 2;
    var cy = playerRect.top + playerRect.height / 2;
    var nodes = player.getElementsByTagName('*');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-center-play')) continue;
      if (el.tagName === 'VIDEO' || el.tagName === 'SVG') continue;
      if ((el.innerText || '').trim()) continue;
      var rect = el.getBoundingClientRect();
      if (rect.width < 40 || rect.width > 140) continue;
      if (rect.height < 24 || rect.height > 110) continue;
      var state = '';
      try { state = window.getComputedStyle(el).backgroundColor; } catch (e) { continue; }
      // PlayerJS красит кнопку в фирменный голубой, иногда с прозрачностью.
      if (state.indexOf('29, 174, 236') === -1) continue;
      var ecx = rect.left + rect.width / 2;
      var ecy = rect.top + rect.height / 2;
      if (Math.abs(ecx - cx) > 120 || Math.abs(ecy - cy) > 100) continue;
      el.setAttribute('data-tv-center-play', '1');
    }
  }

  function updateCenterPlay() {
    var el = ensureCenterPlay();
    if (!el) return;
    var video = findVideo();
    var paused = !video || video.paused;
    // На старте и в конце PlayerJS показывает свою большую кнопку-постер;
    // наш кружок нужен только на паузе в середине фильма.
    var show = paused && video && video.currentTime > 0.5 &&
      (!isFinite(video.duration) || video.currentTime < video.duration - 1);
    el.style.display = show ? 'block' : 'none';
    var player = playerElement();
    if (player) {
      markTimeElements(player, player.getBoundingClientRect());
      if (show) markCenterPlayButton(player);
    }
  }

  var osdTimer = 0;

  function showOsd(text) {
    var host = timeBadgeHost();
    if (!host) return;
    var osd = document.getElementById('tv-osd-badge');
    if (!osd || osd.parentElement !== host) {
      if (osd && osd.parentElement) osd.parentElement.removeChild(osd);
      osd = document.createElement('div');
      osd.id = 'tv-osd-badge';
      osd.className = 'tv-show';
      osd.style.cssText = 'position:absolute;left:50%;bottom:70px;transform:translateX(-50%);' +
        'z-index:2147483000;background:rgba(0,0,0,.75);color:#fff;font:16px/1.4 sans-serif;' +
        'padding:6px 14px;border-radius:6px;pointer-events:none;white-space:nowrap;';
      host.appendChild(osd);
    }
    osd.textContent = text;
    osd.style.display = 'block';
    if (osdTimer) window.clearTimeout(osdTimer);
    osdTimer = window.setTimeout(function () {
      var el = document.getElementById('tv-osd-badge');
      if (el) el.style.display = 'none';
    }, 1200);
  }

  // Последняя слышимая громкость: нужна для возврата звука после mute
  // (PlayerJS API 'mute' только выключает, размьючивать нужно через 'volume').
  var lastAudibleVolume = 0.5;

  function changeVolume(delta) {
    var video = findVideo();
    if (!video) return false;
    if (video.muted && delta > 0) {
      try { video.muted = false; } catch (e) { /* ignore */ }
    }
    var value = Math.max(0, Math.min(1, (video.volume || 0) + delta / 100));
    try { video.volume = value; } catch (e) { /* ignore */ }
    if (value > 0.01) lastAudibleVolume = value;
    playerApi('volume', value);
    showOsd('Громкость: ' + Math.round(value * 100) + '%');
    return true;
  }

  function toggleMute() {
    var video = findVideo();
    if (!video) return false;
    if (video.muted) {
      var target = lastAudibleVolume > 0.01
        ? lastAudibleVolume
        : (video.volume > 0.01 ? video.volume : 0.5);
      try { video.muted = false; video.volume = target; } catch (e) { /* ignore */ }
      playerApi('volume', target);
      showOsd('Звук включён');
    } else {
      if (video.volume > 0.01) lastAudibleVolume = video.volume;
      try { video.muted = true; } catch (e) { /* ignore */ }
      // Важно: без аргумента. api('mute', false) в PlayerJS тоже выключает звук.
      playerApi('mute');
      showOsd('Звук выключен');
    }
    return true;
  }

  var seekSeq = 0;

  function seekTo(seconds) {
    var video = findVideo();
    var target = Math.max(0, Number(seconds) || 0);
    var knownDuration = !!(video && isFinite(video.duration) && video.duration > 0);
    if (knownDuration) target = Math.min(video.duration - 0.5, target);
    var resumePlaying = !video || (!video.paused && !video.ended);
    // Ручная перемотка отменяет прежний отложенный seek (например, от смены
    // перевода), чтобы старое время не перебило новое.
    pendingSeek = null;
    var seq = ++seekSeq;
    var ready = !!(video && video.readyState >= 1 && knownDuration);
    if (ready) {
      playerApi('seek', target);
      try { video.currentTime = target; } catch (e) { /* ignore */ }
    }
    if (!ready) {
      // Поток ещё не готов: запоминаем цель и применим, как только появится
      // метадата/готовность (раньше такой seek молча терялся).
      keepPlaybackPosition(target, false, resumePlaying);
    } else {
      window.setTimeout(function () {
        if (seq !== seekSeq || pendingSeek) return;
        var current = findVideo();
        if (!current) return;
        if (Math.abs(current.currentTime - target) > 5) {
          keepPlaybackPosition(target, false, resumePlaying);
        }
      }, 600);
    }
    updateTimeBadge();
    return true;
  }

  // Поиск: заполняем штатное поле и нажимаем кнопку сайта.
  function tvSearch(query) {
    var el = document.getElementById('search-field');
    if (!el) return false;
    var form = el.form;
    var btn = (form && form.querySelector('.b-search__submit')) ||
      document.querySelector('.b-search__submit');
    el.value = query;
    try {
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
    } catch (e) {
      /* ignore */
    }
    if (btn && typeof btn.click === 'function') {
      btn.click();
      return true;
    }
    if (form) {
      form.submit();
      return true;
    }
    return false;
  }

  /* ---------- Живой поиск сайта в режиме курсора ---------- */

  // Сайт скрывает список подсказок через 350 мс после blur поля ввода.
  // На ТВ, чтобы добраться до списка курсором, фокус с поля приходится
  // снимать раньше — список исчезал. В режиме курсора удерживаем его
  // открытым, пока есть результаты; закрываем при очистке поля, Escape
  // или клике вне формы поиска.
  function syncCursorClass() {
    var root = document.documentElement;
    if (!root) return;
    if (CONFIG.cursorControl) root.classList.add('tv-cursor');
    else root.classList.remove('tv-cursor');
  }

  var SEARCH_STATE_KEY = 'tv:search:v2';
  var SEARCH_STATE_TTL_MS = 60 * 60 * 1000;

  function searchStateKey() {
    return SEARCH_STATE_KEY + ':' + location.origin + location.pathname;
  }

  function safeHintHref(raw) {
    if (!raw || typeof raw !== 'string') return null;
    try {
      var u = new URL(raw, location.href);
      if (u.protocol !== 'https:' && u.protocol !== 'http:') return null;
      if (u.origin !== location.origin) return null;
      if (u.username || u.password) return null;
      return u.href;
    } catch (e) {
      return null;
    }
  }

  function collectHintItems(res) {
    var items = [];
    if (!res) return items;
    var links = res.querySelectorAll('li a[href]');
    for (var i = 0; i < links.length && items.length < 10; i++) {
      var href = safeHintHref(links[i].getAttribute('href') || '');
      if (!href) continue;
      var text = (links[i].innerText || links[i].textContent || '')
        .replace(/\s+/g, ' ').trim().slice(0, 240);
      if (!text) continue;
      items.push({ href: href, text: text });
    }
    return items;
  }

  // Живые подсказки сайта не имеют URL, поэтому храним только строку запроса
  // и безопасный структурированный список ссылок (без HTML). При возврате
  // пересобираем DOM через createElement/textContent после проверки origin,
  // пути, срока жизни и https-ссылок того же origin.
  function saveSearchState(input, res, q) {
    try {
      var items = collectHintItems(res);
      if (!items.length) {
        sessionStorage.removeItem(searchStateKey());
        return;
      }
      sessionStorage.setItem(searchStateKey(), JSON.stringify({
        origin: location.origin,
        path: location.pathname,
        q: q,
        ts: Date.now(),
        items: items
      }));
    } catch (e) {
      /* ignore */
    }
  }

  function clearSearchState() {
    try { sessionStorage.removeItem(searchStateKey()); } catch (e) { /* ignore */ }
  }

  function updateSearchKeep() {
    var input = document.getElementById('search-field');
    var res = document.getElementById('search-results');
    if (!input || !res) return;
    if (!CONFIG.cursorControl) {
      res.classList.remove('tv-search-keep');
      clearSearchState();
      return;
    }
    var q = (input.value || '').replace(/^\s+|\s+$/g, '');
    var placeholder = input.getAttribute('data-default') || 'Поиск фильмов и сериалов';
    var hasItems = !!res.querySelector('li a[href]');
    var active = hasItems && q.length > 0 && q !== placeholder;
    var form = document.getElementById('search');
    if (active) {
      res.classList.add('tv-search-keep');
      if (form) form.classList.add('tv-search-form-keep');
      saveSearchState(input, res, q);
    } else {
      res.classList.remove('tv-search-keep');
      if (form) form.classList.remove('tv-search-form-keep');
      clearSearchState();
    }
  }

  function dismissSearchKeep() {
    var res = document.getElementById('search-results');
    if (res) res.classList.remove('tv-search-keep');
    var form = document.getElementById('search');
    if (form) form.classList.remove('tv-search-form-keep');
    clearSearchState();
  }

  function restoreSearchHints(st) {
    try {
      if (!st || typeof st !== 'object') return false;
      if (st.origin !== location.origin || st.path !== location.pathname) return false;
      var now = Date.now();
      if (typeof st.ts !== 'number' || st.ts > now + 60000 || now - st.ts > SEARCH_STATE_TTL_MS) return false;
      if (typeof st.q !== 'string' || !st.q || st.q.length > 240) return false;
      if (!Object.prototype.toString.call(st.items) || String(Object.prototype.toString.call(st.items)) !== '[object Array]') return false;
      if (!st.items.length || st.items.length > 10) return false;
      var input = document.getElementById('search-field');
      var res = document.getElementById('search-results');
      if (!input || !res) return false;
      var ul = document.createElement('ul');
      ul.className = 'b-search__section_list tv-show';
      for (var i = 0; i < st.items.length; i++) {
        var item = st.items[i];
        if (!item || typeof item !== 'object') continue;
        var href = safeHintHref(item.href);
        var text = typeof item.text === 'string' ? item.text.replace(/\s+/g, ' ').trim().slice(0, 240) : '';
        if (!href || !text) continue;
        var li = document.createElement('li');
        li.className = 'tv-show';
        var a = document.createElement('a');
        a.className = 'tv-show';
        a.setAttribute('href', href);
        var span = document.createElement('span');
        span.className = 'enty tv-show';
        span.textContent = text;
        a.appendChild(span);
        li.appendChild(a);
        ul.appendChild(li);
      }
      if (!ul.children.length) return false;
      while (res.firstChild) res.removeChild(res.firstChild);
      var section = document.createElement('div');
      section.className = 'b-search__live_section tv-show';
      section.appendChild(ul);
      res.appendChild(section);
      res.style.display = 'block';
      input.value = st.q;
      res.classList.add('tv-search-keep');
      var form = document.getElementById('search');
      if (form) form.classList.add('tv-search-form-keep');
      return true;
    } catch (e) {
      return false;
    }
  }

  // После возврата с открытого фильма восстанавливаем введённый запрос и
  // показанный список подсказок (WebView перезагружает страницу с типом
  // навигации back_forward, динамический список сам по себе не сохраняется).
  function restoreSearchState() {
    try {
      var entries = performance.getEntriesByType ? performance.getEntriesByType('navigation') : null;
      var navType = entries && entries[0] ? entries[0].type : '';
      if (!navType && performance.navigation) {
        navType = performance.navigation.type === 2 ? 'back_forward' : '';
      }
      if (navType !== 'back_forward') return false;
      var raw = sessionStorage.getItem(searchStateKey());
      if (!raw) return false;
      var st = JSON.parse(raw);
      if (!restoreSearchHints(st)) {
        clearSearchState();
        return false;
      }
      return true;
    } catch (e) {
      return false;
    }
  }

  function setupSearchKeep() {
    syncCursorClass();
    var res = document.getElementById('search-results');
    var input = document.getElementById('search-field');
    if (!res || res.getAttribute('data-tv-search-watch')) return;
    res.setAttribute('data-tv-search-watch', '1');
    try {
      var obs = new MutationObserver(updateSearchKeep);
      obs.observe(res, { childList: true, subtree: true });
    } catch (e) {
      /* ignore */
    }
    if (input && !input.getAttribute('data-tv-search-watch')) {
      input.setAttribute('data-tv-search-watch', '1');
      input.addEventListener('input', updateSearchKeep, true);
      input.addEventListener('keyup', function (e) {
        if (e.keyCode === 27 || e.key === 'Escape') dismissSearchKeep();
        else updateSearchKeep();
      }, true);
      input.addEventListener('focus', updateSearchKeep, true);
      input.addEventListener('blur', function () {
        // Сайт скрывает список через 350 мс; класс tv-search-keep должен
        // остаться, а при пустом запросе — сняться.
        window.setTimeout(updateSearchKeep, 420);
      }, true);
    }
    document.addEventListener('click', function (event) {
      var form = document.getElementById('search');
      var r = document.getElementById('search-results');
      if (!form || !r) return;
      if (event.target && (form.contains(event.target) || r.contains(event.target))) return;
      dismissSearchKeep();
    }, true);
    document.addEventListener('keydown', function (event) {
      if (event.keyCode === 27 || event.key === 'Escape') dismissSearchKeep();
    }, true);
    restoreSearchState();
    updateSearchKeep();
  }

  function playerInfo() {
    var translators = [];
    if (RESUME.translator) {
      var items = document.querySelectorAll(RESUME.translator);
      var attr = RESUME.translatorAttr || 'data-translator_id';
      for (var i = 0; i < items.length; i++) {
        var tLabel = translatorRawLabel(items[i]);
        if (!tLabel) continue;
        translators.push({
          id: items[i].getAttribute(attr) || '',
          label: tLabel,
          active: items[i].classList.contains('active') || items[i].classList.contains('act'),
          disabled: items[i].classList.contains('disabled')
        });
      }
    }
    var video = mainVideoElement() || findVideo();
    var qi = getQualityInfo();
    var subs = subtitleTracksSync();
    return {
      translators: translators,
      quality: qi.current,
      qualities: qi.options,
      qualitiesValid: qi.valid,
      volume: video ? Math.round((video.volume || 0) * 100) : 0,
      muted: video ? !!video.muted : false,
      position: video ? Math.max(0, Math.round(video.currentTime || 0)) : 0,
      duration: video && isFinite(video.duration) ? Math.max(0, Math.round(video.duration)) : 0,
      subtitles: subs.tracks,
      subtitleOff: !subs.tracks.some(function (t) { return t.active; }),
      hasVideo: !!video,
      paused: video ? !!video.paused : true,
      episode: currentEpisodeInfo(),
      nextEpisode: nextEpisodeInfo(),
      prevEpisode: prevEpisodeInfo()
    };
  }

  // Пауза на время нативных диалогов плеера: иначе видео играет за меню
  // и позиция «уплывает», пока пользователь читает пункты.
  var dialogPausedUs = false;

  function pauseForDialog() {
    var video = findVideo();
    if (!video || video.paused || video.ended) return '0';
    pausePlayer();
    dialogPausedUs = true;
    return '1';
  }

  function resumeAfterDialog() {
    if (!dialogPausedUs) return '0';
    dialogPausedUs = false;
    var video = findVideo();
    if (video && video.paused && !video.ended) playPlayer();
    return '1';
  }

  // Забирает состояние воспроизведения, которое было до открытия нативного
  // диалога, и снимает автоматическое возобновление releasePlayerDialog:
  // сама операция (качество/перевод/субтитры) восстановит паузу/игру после
  // подтверждения. Если до диалога видео стояло на паузе, вернёт false.
  function takeDialogPlayback() {
    var video = mainVideoElement() || findVideo();
    var playing = dialogPausedUs || !!(video && !video.paused && !video.ended && !sleepStopPending);
    if (sleepStopPending) playing = false;
    dialogPausedUs = false;
    return !!playing;
  }

  // Субтитры PlayerJS: подтверждённый список через CDNPlayer.api('subtitles'/'subtitle')
  // и/или фактическое меню #cdnplayer_settings [f2id]; плюс нативные track.
  function normKey(value) {
    return String(value == null ? '' : value).replace(/\s+/g, ' ').trim().toLowerCase();
  }

  function translatorRawLabel(el) {
    if (!el) return '';
    return String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
  }

  function translatorLabelKey(elOrText) {
    return normKey(elOrText && elOrText.nodeType ? translatorRawLabel(elOrText) : elOrText);
  }

  function translatorNodeList() {
    if (!RESUME.translator) return [];
    var out = [];
    try {
      var nodes = document.querySelectorAll(RESUME.translator);
      for (var i = 0; i < nodes.length; i++) out.push(nodes[i]);
    } catch (e) { /* ignore */ }
    return out;
  }

  function translatorElementsById(id) {
    var idStr = String(id == null ? '' : id);
    var attr = translatorAttrName();
    var items = translatorNodeList();
    var out = [];
    for (var i = 0; i < items.length; i++) {
      if ((items[i].getAttribute(attr) || '') === idStr) out.push(items[i]);
    }
    return out;
  }

  // Вариант озвучки — это пара ID + нормализованное читаемое название.
  // Если название не передано (старые записи), допускается только уникальный ID.
  function findTranslatorVariant(id, expectedLabel) {
    var byId = translatorElementsById(id);
    var wantedKey = normKey(expectedLabel || '');
    if (wantedKey) {
      for (var i = 0; i < byId.length; i++) {
        if (translatorLabelKey(byId[i]) === wantedKey) return byId[i];
      }
      return null;
    }
    return byId.length === 1 ? byId[0] : null;
  }

  function activeTranslatorElements() {
    var items = translatorNodeList();
    var out = [];
    for (var i = 0; i < items.length; i++) {
      if (items[i].classList &&
          (items[i].classList.contains('active') || items[i].classList.contains('act'))) {
        out.push(items[i]);
      }
    }
    return out;
  }

  function isTranslatorVariantActive(id, labelKey) {
    var actives = activeTranslatorElements();
    if (actives.length !== 1) return false;
    var el = actives[0];
    var idStr = String(id == null ? '' : id);
    if ((el.getAttribute(translatorAttrName()) || '') !== idStr) return false;
    var key = normKey(labelKey || '');
    return !!key && translatorLabelKey(el) === key;
  }

  function isOffSubtitleLabel(label) {
    var k = normKey(label);
    return !k || k === 'откл.' || k === 'откл' || k === 'выкл.' || k === 'выкл' ||
      k === 'off' || k === 'без субтитров' || k === 'disabled';
  }

  function subtitleLanguageForLabel(label) {
    var t = normKey(label);
    if (!t) return '';
    if (t.indexOf('русск') >= 0 || t.indexOf('russian') >= 0 || t === 'ru') return 'ru';
    if (t.indexOf('укра') >= 0 || t.indexOf('ukrain') >= 0 || t === 'uk') return 'uk';
    if (t.indexOf('english') >= 0 || t.indexOf('англ') >= 0 || t === 'en') return 'en';
    return '';
  }

  function normalizeLanguageCode(raw) {
    var s = normKey(raw);
    if (!s) return '';
    var code = s.split(/[-_]/)[0];
    if (code === 'ru' || code === 'rus') return 'ru';
    if (code === 'uk' || code === 'ukr') return 'uk';
    if (code === 'en' || code === 'eng') return 'en';
    if (/^[a-z]{2,3}$/.test(code)) return code;
    return subtitleLanguageForLabel(raw);
  }

  function nativeSubtitleTracks(video) {
    var out = [];
    var tracks = [];
    try { tracks = (video && video.textTracks) || []; } catch (e) { tracks = []; }
    var seen = {};
    for (var i = 0; i < tracks.length; i++) {
      var tr = tracks[i] || {};
      var kind = normKey(tr.kind || '');
      if (kind && kind !== 'subtitles' && kind !== 'captions') continue;
      var label = String(tr.label || tr.language || '').replace(/\s+/g, ' ').trim();
      if (!label) label = 'Дорожка ' + (i + 1);
      var language = normalizeLanguageCode(tr.language) || subtitleLanguageForLabel(label);
      var baseId = 'native:' + (language || '') + ':' + normKey(label);
      var id = baseId;
      var n = 2;
      while (seen[id]) { id = baseId + '#' + n; n++; }
      seen[id] = 1;
      out.push({
        id: id,
        source: 'native',
        label: label,
        language: language,
        active: tr.mode === 'showing',
        _index: i
      });
    }
    return out;
  }

  function getPjsSubtitleState() {
    var out = { supported: false, apiSupported: false, labels: [], activeLabel: '', off: true };
    try {
      if (window.CDNPlayer && typeof CDNPlayer.api === 'function') {
        var raw = CDNPlayer.api('subtitles');
        var active = CDNPlayer.api('subtitle');
        if (Array.isArray(raw)) {
          out.supported = true;
          out.apiSupported = true;
          for (var i = 0; i < raw.length; i++) {
            var label = String(raw[i] == null ? '' : raw[i]).replace(/\s+/g, ' ').trim();
            if (!label || isOffSubtitleLabel(label)) continue;
            var duplicate = false;
            for (var d = 0; d < out.labels.length; d++) {
              if (normKey(out.labels[d]) === normKey(label)) { duplicate = true; break; }
            }
            if (!duplicate) out.labels.push(label);
          }
          var activeText = typeof active === 'string' ? active.replace(/\s+/g, ' ').trim() : '';
          if (activeText && !isOffSubtitleLabel(activeText)) out.activeLabel = activeText;
          out.off = !out.activeLabel;
        }
      }
    } catch (e) {
      out.supported = false;
    }
    if (!out.supported && subtitleMenuCache.length) {
      for (var m = 0; m < subtitleMenuCache.length; m++) {
        var item = subtitleMenuCache[m];
        if (!item || isOffSubtitleLabel(item.label)) continue;
        out.labels.push(item.label);
        if (item.active) out.activeLabel = item.label;
      }
      if (out.labels.length) {
        out.supported = true;
        out.off = !out.activeLabel;
      }
    }
    return out;
  }

  function subtitleTracksSync() {
    var video = mainVideoElement() || findVideo();
    var pjsState = getPjsSubtitleState();
    var labels = pjsState.labels.slice();
    if (pjsState.activeLabel) {
      var hasActive = false;
      for (var i = 0; i < labels.length; i++) {
        if (normKey(labels[i]) === normKey(pjsState.activeLabel)) { hasActive = true; break; }
      }
      if (!hasActive) labels.push(pjsState.activeLabel);
    }
    var pjs = [];
    var seen = {};
    for (var j = 0; j < labels.length; j++) {
      var label = labels[j];
      var id = 'pjs:' + normKey(label);
      if (!id || seen[id]) continue;
      seen[id] = 1;
      pjs.push({
        id: id,
        source: 'playerjs',
        label: label,
        language: subtitleLanguageForLabel(label),
        active: !!pjsState.activeLabel && normKey(pjsState.activeLabel) === normKey(label)
      });
    }
    var natives = nativeSubtitleTracks(video);
    return {
      tracks: pjs.concat(natives),
      pjs: pjs,
      native: natives,
      pjsSupported: pjsState.apiSupported,
      pjsOff: pjsState.off
    };
  }

  function postPlayerAction(action, requestId, ok, reason, extra) {
    var payload = {
      type: 'playerAction',
      action: action || '',
      requestId: String(requestId || ''),
      ok: !!ok,
      reason: reason || ''
    };
    if (extra) {
      for (var k in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, k)) payload[k] = extra[k];
      }
    }
    postHostMessage(payload);
  }

  function cancelPlayerActions(reason) {
    var why = reason || 'cancelled';
    if (activeQualityOp && activeQualityOp.active) activeQualityOp.cancelReason = why;
    if (activeTranslatorOp && activeTranslatorOp.active) activeTranslatorOp.cancelReason = why;
    if (activeSubtitleOp && activeSubtitleOp.active) activeSubtitleOp.cancelReason = why;
    subtitleCollectSeq++;
  }

  function cancelResumeStabilization() {
    resumeStabilizeCancelled = true;
  }

  function isSettingsOpen() {
    var root = document.getElementById('cdnplayer_settings');
    if (!root) return false;
    var cs = window.getComputedStyle(root);
    return !!cs && cs.display !== 'none' && cs.visibility !== 'hidden';
  }

  function isUsableMenuControl(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return false;
    var cs = window.getComputedStyle(el);
    return !!cs && cs.display !== 'none' && cs.visibility !== 'hidden';
  }

  function findSettingsMenuControl() {
    var gear = document.querySelector('[data-tv-gear]');
    if (isUsableMenuControl(gear)) return gear;
    var cc = document.querySelector('[data-tv-cc]');
    if (isUsableMenuControl(cc)) return cc;
    var icon = document.querySelector('#cdnplayer_control_cc_icon0,#cdnplayer_control_cc_bg,#cdnplayer_control_cc');
    if (isUsableMenuControl(icon)) {
      var r = icon.getBoundingClientRect();
      try {
        var hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
        if (hit && hit.closest && hit.closest('#player')) return hit;
      } catch (e) { /* ignore */ }
      return icon;
    }
    return null;
  }

  function ensureGearControl(cb) {
    var attempts = 0;
    function step() {
      try {
        var player = document.querySelector('#oframecdnplayer') || playerElement();
        if (player) {
          var pr = player.getBoundingClientRect();
          if (pr.top < 0 || pr.bottom > window.innerHeight ||
              pr.left < 0 || pr.right > window.innerWidth) {
            var scrollYNow = window.pageYOffset || document.documentElement.scrollTop || 0;
            var docTop = pr.top + scrollYNow;
            var targetY = Math.max(0, docTop - Math.max(0, (window.innerHeight - pr.height) / 2));
            try {
              window.scrollTo({ top: targetY, left: 0, behavior: 'instant' });
            } catch (eS) {
              window.scrollTo(0, targetY);
            }
          }
        }
      } catch (e0) { /* ignore */ }
      var gear = findSettingsMenuControl();
      if (gear) { cb(gear); return; }
      try {
        var player2 = document.querySelector('#oframecdnplayer') || playerElement();
        if (player2) {
          var pr2 = player2.getBoundingClientRect();
          var hx = pr2.left + pr2.width / 2;
          var hy = Math.min(window.innerHeight - 4, pr2.bottom - 24);
          wakePlayerControlsAt(hx, hy);
        }
      } catch (e1) { /* ignore */ }
      try {
        var video = mainVideoElement() || findVideo();
        if (video) video.dispatchEvent(new Event('touchstart', { bubbles: true }));
      } catch (e) { /* ignore */ }
      try { wakePlayerControls(); } catch (e2) { /* ignore */ }
      try { enhancePlayerControls(); } catch (e3) { /* ignore */ }
      gear = findSettingsMenuControl();
      if (gear) { cb(gear); return; }
      attempts++;
      if (attempts >= 8) { cb(null); return; }
      window.setTimeout(step, 150);
    }
    step();
  }

  function openSettingsMenu(cb) {
    if (isSettingsOpen()) { cb(true); return; }
    if (settingsMenuSavedScrollY === null) {
      settingsMenuSavedScrollY = window.scrollY || 0;
    }
    ensureGearControl(function (gear) {
      if (!gear) { cb(false); return; }
      window.__tvGearClickSkip = true;
      try { clickPlayerControl(gear); } catch (e) { /* ignore */ }
      window.__tvGearClickSkip = false;
      var tries = 0;
      function waitOpen() {
        if (isSettingsOpen()) {
          window.setTimeout(function () { cb(true); }, 250);
          return;
        }
        tries++;
        if (tries >= 10) { cb(false); return; }
        window.setTimeout(waitOpen, 100);
      }
      window.setTimeout(waitOpen, 60);
    });
  }

  function closeSettingsMenu(cb) {
    function restoreScroll() {
      if (settingsMenuSavedScrollY !== null) {
        var y = settingsMenuSavedScrollY;
        settingsMenuSavedScrollY = null;
        try { window.scrollTo(0, y); } catch (e) { /* ignore */ }
      }
    }
    function finish() {
      restoreScroll();
      cb();
    }
    if (!isSettingsOpen()) { finish(); return; }
    var control = findSettingsMenuControl();
    if (control) {
      window.__tvGearClickSkip = true;
      try { clickPlayerControl(control); } catch (e) { /* ignore */ }
      window.__tvGearClickSkip = false;
    }
    var tries = 0;
    function waitClosed() {
      if (!isSettingsOpen()) { finish(); return; }
      tries++;
      if (tries >= 8) { finish(); return; }
      window.setTimeout(waitClosed, 80);
    }
    window.setTimeout(waitClosed, 100);
  }

  function findSubtitleSettingsRow() {
    var rows = document.querySelectorAll('#cdnplayer_settings [data-tv-control], #player [data-tv-control]');
    for (var i = 0; i < rows.length; i++) {
      var row = rows[i];
      if (!isVisible(row)) continue;
      // В открытом подменю строка-заголовок «Субтитры Параметры» тоже может
      // иметь data-tv-control; кликать по ней нельзя.
      if (row.hasAttribute && row.hasAttribute('f2id')) continue;
      var text = (row.innerText || '').replace(/\s+/g, ' ').trim();
      if (/^(Субтитры|Subtitles)(\s|$)/i.test(text)) return row;
    }
    return null;
  }

  function subtitleMenuItemsVisible() {
    var nodes = document.querySelectorAll('#cdnplayer_settings [f2id], #player [f2id]');
    for (var i = 0; i < nodes.length; i++) {
      if (nodes[i].getAttribute('f2id') === '0') continue;
      if (isVisible(nodes[i])) return true;
    }
    return false;
  }

  function collectSubtitleMenuItems(cb) {
    openSettingsMenu(function (opened) {
      if (!opened) { cb([]); return; }
      var row = findSubtitleSettingsRow();
      if (row) {
        try { clickPlayerControl(row); } catch (e) {
          closeSettingsMenu(function () { cb([]); });
          return;
        }
      } else if (!subtitleMenuItemsVisible()) {
        closeSettingsMenu(function () { cb([]); });
        return;
      }
      var tries = 0;
      function readItems() {
        var nodes = document.querySelectorAll('#cdnplayer_settings [f2id], #player [f2id]');
        var items = [];
        for (var i = 0; i < nodes.length; i++) {
          var e = nodes[i];
          if (!isVisible(e)) continue;
          var fid = e.getAttribute('f2id');
          if (fid === '0') continue;
          var txt = (e.innerText || '').replace(/\s+/g, ' ').trim();
          if (!txt || txt === 'Параметры' || txt.indexOf('Субтитры Параметры') === 0) continue;
          var cls = String(e.className || '');
          items.push({ f2id: fid, label: txt, active: cls.indexOf('pjs-cdnplayer-active-menu') >= 0 });
        }
        if (!items.length && tries < 12) {
          tries++;
          window.setTimeout(readItems, 100);
          return;
        }
        subtitleMenuCache = items.slice();
        closeSettingsMenu(function () { cb(items); });
      }
      window.setTimeout(readItems, 160);
    });
  }

  function clickPjsSubtitleMenu(label, wantOff, cb) {
    var done = false;
    function finish(ok, reason) {
      if (done) return;
      done = true;
      cb(ok, reason || '');
    }
    openSettingsMenu(function (opened) {
      if (!opened) { finish(false, 'menu_unavailable'); return; }
      var row = findSubtitleSettingsRow();
      if (row) {
        try { clickPlayerControl(row); } catch (e) {
          closeSettingsMenu(function () { finish(false, 'click_failed'); });
          return;
        }
      } else if (!subtitleMenuItemsVisible()) {
        closeSettingsMenu(function () { finish(false, 'track_unavailable'); });
        return;
      }
      var tries = 0;
      function findItem() {
        var nodes = document.querySelectorAll('#cdnplayer_settings [f2id], #player [f2id]');
        var found = null;
        for (var i = 0; i < nodes.length; i++) {
          var e = nodes[i];
          if (!isVisible(e)) continue;
          var fid = e.getAttribute('f2id');
          if (fid === '0') continue;
          var txt = (e.innerText || '').replace(/\s+/g, ' ').trim();
          if (!txt || txt === 'Параметры' || txt.indexOf('Субтитры Параметры') === 0) continue;
          var match = wantOff ? isOffSubtitleLabel(txt) : (normKey(txt) === normKey(label));
          if (match) { found = e; break; }
        }
        if (!found && tries < 12) {
          tries++;
          window.setTimeout(findItem, 100);
          return;
        }
        if (!found) {
          closeSettingsMenu(function () { finish(false, 'track_unavailable'); });
          return;
        }
        try { clickPlayerControl(found); } catch (e2) {
          closeSettingsMenu(function () { finish(false, 'click_failed'); });
          return;
        }
        window.setTimeout(function () {
          if (isSettingsOpen()) closeSettingsMenu(function () { finish(true, 'clicked'); });
          else finish(true, 'clicked');
        }, 250);
      }
      window.setTimeout(findItem, 140);
    });
  }

  function verifyPjsSubtitle(wantOff, label, cb) {
    var tries = 0;
    function checkApi() {
      var st = getPjsSubtitleState();
      if (st.apiSupported) {
        var ok = wantOff ? st.off : (normKey(st.activeLabel) === normKey(label));
        if (ok) { cb(true); return; }
        tries++;
        if (tries < 8) {
          window.setTimeout(checkApi, 150);
          return;
        }
      }
      collectSubtitleMenuItems(function (items) {
        if (wantOff) {
          var anyActive = false;
          for (var i = 0; i < items.length; i++) {
            if (items[i].active && !isOffSubtitleLabel(items[i].label)) anyActive = true;
          }
          cb(!anyActive);
        } else {
          var found = false;
          for (var j = 0; j < items.length; j++) {
            if (items[j].active && normKey(items[j].label) === normKey(label)) found = true;
          }
          cb(found);
        }
      });
    }
    checkApi();
  }

  function disableAllNativeTracks() {
    var v = mainVideoElement() || findVideo();
    var tracks = [];
    try { tracks = (v && v.textTracks) || []; } catch (e) { tracks = []; }
    for (var i = 0; i < tracks.length; i++) {
      try { tracks[i].mode = 'disabled'; } catch (e2) { /* ignore */ }
    }
  }

  function collectSubtitleTracksAsync(requestId) {
    var seq = ++subtitleCollectSeq;
    var sync = subtitleTracksSync();
    if (sync.pjsSupported || sync.native.length) {
      postPlayerAction('collectSubtitles', requestId, true, sync.tracks.length ? 'ok' : 'empty', {
        tracks: sync.tracks,
        off: !sync.tracks.some(function (t) { return t.active; }),
        pjsAvailable: sync.pjsSupported
      });
      return true;
    }
    collectSubtitleMenuItems(function (items) {
      if (seq !== subtitleCollectSeq) return;
      var tracks = [];
      var seen = {};
      for (var i = 0; i < items.length; i++) {
        if (isOffSubtitleLabel(items[i].label)) continue;
        var id = 'pjs:' + normKey(items[i].label);
        if (!id || seen[id]) continue;
        seen[id] = 1;
        tracks.push({
          id: id,
          source: 'playerjs',
          label: items[i].label,
          language: subtitleLanguageForLabel(items[i].label),
          active: !!items[i].active
        });
      }
      postPlayerAction('collectSubtitles', requestId, true, tracks.length ? 'ok' : 'empty', {
        tracks: tracks,
        off: !tracks.some(function (t) { return t.active; }),
        pjsAvailable: false
      });
    });
    return true;
  }

  function setSubtitleChoice(params, requestId, desiredPlaying) {
    params = params || {};
    var mode = String(params.mode || 'off');
    if (activeSubtitleOp && activeSubtitleOp.active) activeSubtitleOp.cancelReason = 'superseded';
    var v0 = mainVideoElement() || findVideo();
    var wasPlaying = typeof desiredPlaying === 'boolean'
      ? desiredPlaying
      : !!(v0 && !v0.paused && !v0.ended && !sleepStopPending);
    if (sleepStopPending) wasPlaying = false;
    var op = { active: true, requestId: String(requestId || ''), cancelReason: '' };
    activeSubtitleOp = op;

    function restorePause() {
      var v = mainVideoElement() || findVideo();
      if (!v) return;
      if (wasPlaying && !sleepStopPending) {
        if (v.paused && !v.ended) { try { playPlayer(); } catch (e) { /* ignore */ } }
      } else if (!v.paused) {
        try { pausePlayer(); } catch (e2) { /* ignore */ }
      }
    }

    function finish(ok, reason) {
      if (!op.active) return;
      op.active = false;
      if (activeSubtitleOp === op) activeSubtitleOp = null;
      if (ok) restorePause();
      var subs = subtitleTracksSync();
      var active = null;
      for (var i = 0; i < subs.tracks.length; i++) {
        if (subs.tracks[i].active) { active = subs.tracks[i]; break; }
      }
      var v = mainVideoElement() || findVideo();
      postPlayerAction('subtitle', op.requestId, ok, reason || '', {
        off: !active,
        activeId: active ? active.id : '',
        activeLabel: active ? active.label : '',
        language: active ? active.language : '',
        paused: v ? !!v.paused : true,
        playing: v ? (!v.paused && !v.ended) : false
      });
    }

    function cancelled() {
      if (op.cancelReason) { finish(false, op.cancelReason); return true; }
      if (sleepStopPending) { finish(false, 'sleep_stop'); return true; }
      return false;
    }

    if (mode === 'off') {
      disableAllNativeTracks();
      var layer0 = document.getElementById('pjs_cdnplayer_subtitle');
      if (layer0) layer0.setAttribute('data-tv-sub-off', '1');
      var pjs0 = getPjsSubtitleState();
      var hasPjs = pjs0.supported
        ? (pjs0.labels.length > 0 || !pjs0.off)
        : (subtitleMenuCache.length > 0);
      function confirmOffWithoutMenu() {
        var layer = document.getElementById('pjs_cdnplayer_subtitle');
        if (layer) layer.setAttribute('data-tv-sub-off', '1');
        disableAllNativeTracks();
        finish(true, 'off');
      }
      if (pjs0.supported && (pjs0.off || !hasPjs)) {
        confirmOffWithoutMenu();
        return true;
      }
      if (!pjs0.supported && !hasPjs) {
        clickPjsSubtitleMenu('', true, function (clicked, reason) {
          if (cancelled()) return;
          if (clicked || reason === 'track_unavailable' || reason === 'menu_unavailable') {
            confirmOffWithoutMenu();
          } else {
            finish(false, reason || 'off_failed');
          }
        });
        return true;
      }
      clickPjsSubtitleMenu('', true, function (clicked, reason) {
        if (cancelled()) return;
        if (!clicked) { finish(false, reason || 'off_failed'); return; }
        var layer = document.getElementById('pjs_cdnplayer_subtitle');
        if (layer) layer.setAttribute('data-tv-sub-off', '1');
        verifyPjsSubtitle(true, '', function (confirmed) {
          if (cancelled()) return;
          if (confirmed) confirmOffWithoutMenu();
          else finish(false, 'off_unconfirmed');
        });
      });
      return true;
    }

    if (mode === 'track') {
      var source = String(params.source || 'playerjs');
      var wantedId = String(params.id || '');
      var wantedLabel = String(params.label || '').replace(/\s+/g, ' ').trim();
      if (!wantedId) { finish(false, 'track_unavailable'); return false; }
      if (source === 'native') {
        var applyNativeTrack = function () {
          disableAllNativeTracks();
          var v = mainVideoElement() || findVideo();
          var list = nativeSubtitleTracks(v);
          var target = null;
          for (var i = 0; i < list.length; i++) {
            if (list[i].id === wantedId) { target = list[i]; break; }
          }
          if (!target) { finish(false, 'track_unavailable'); return; }
          var tracks = [];
          try { tracks = (v && v.textTracks) || []; } catch (e) { tracks = []; }
          try {
            for (var j = 0; j < tracks.length; j++) {
              tracks[j].mode = (j === target._index ? 'showing' : 'disabled');
            }
          } catch (e2) {
            finish(false, 'native_failed');
            return;
          }
          var after = nativeSubtitleTracks(v);
          var active = null;
          for (var k = 0; k < after.length; k++) {
            if (after[k].active) { active = after[k]; break; }
          }
          if (!active || active.id !== wantedId) {
            finish(false, 'track_unconfirmed');
            return;
          }
          var layer = document.getElementById('pjs_cdnplayer_subtitle');
          if (layer) layer.setAttribute('data-tv-sub-off', '1');
          finish(true, 'selected');
        };
        var pjsState = getPjsSubtitleState();
        var pjsListed = pjsState.supported
          ? (pjsState.labels.length > 0 || !pjsState.off)
          : (subtitleMenuCache.length > 0);
        if (!pjsListed) {
          applyNativeTrack();
          return true;
        }
        clickPjsSubtitleMenu('', true, function () {
          if (cancelled()) return;
          applyNativeTrack();
        });
        return true;
      }
      disableAllNativeTracks();
      var pjsNow = getPjsSubtitleState();
      if (pjsNow.apiSupported) {
        var present = false;
        for (var pi = 0; pi < pjsNow.labels.length; pi++) {
          if (normKey(pjsNow.labels[pi]) === normKey(wantedLabel)) { present = true; break; }
        }
        if (!present) { finish(false, 'track_unavailable'); return true; }
      }
      clickPjsSubtitleMenu(wantedLabel, false, function (clicked, reason) {
        if (cancelled()) return;
        if (!clicked) { finish(false, reason || 'track_unavailable'); return; }
        verifyPjsSubtitle(false, wantedLabel, function (confirmed) {
          if (cancelled()) return;
          if (!confirmed) { finish(false, 'track_unconfirmed'); return; }
          var layer = document.getElementById('pjs_cdnplayer_subtitle');
          if (layer) layer.removeAttribute('data-tv-sub-off');
          finish(true, 'selected');
        });
      });
      return true;
    }

    finish(false, 'bad_request');
    return false;
  }

  function setSubtitle(label) {
    var text = String(label == null ? '' : label).replace(/\s+/g, ' ').trim();
    if (typeof label === 'number') {
      var v = mainVideoElement() || findVideo();
      var tracks = (v && v.textTracks) || [];
      if (label >= 0 && label < tracks.length) {
        for (var i = 0; i < tracks.length; i++) {
          try { tracks[i].mode = (i === label ? 'showing' : 'disabled'); } catch (e) { /* ignore */ }
        }
        return true;
      }
      return false;
    }
    if (isOffSubtitleLabel(text)) {
      return setSubtitleChoice({ mode: 'off' }, 'legacy-sub-' + Date.now(), undefined);
    }
    return setSubtitleChoice({
      mode: 'track', source: 'playerjs', id: 'pjs:' + normKey(text), label: text
    }, 'legacy-sub-' + Date.now(), undefined);
  }

  function prepareSubtitles() {
    postHostMessage({ type: 'subtitlesMenu' });
  }

  // Сайт рисует переводы/серии/сезоны то не-ссылками (span/li — выбор идёт
  // AJAX-запросом на текущем зеркале), то ссылками <a href="...rezka-tv.org/...">.
  // У ссылок обработчик сайта сознательно ничего не делает (условие
  // tagName != 'a'), а переход на чужой домен блокирует NavigationGuard —
  // «нажатие ни к чему не приводит» (сериал «Тело», «Дубляж официальный»).
  // Тот же пункт, заменённый на span с теми же атрибутами, проходит проверку
  // в обработчике сайта и переключается AJAX'ом без ухода с текущего зеркала.
  function isSwitcherItem(el) {
    if (!el || !el.classList) return false;
    return el.classList.contains('b-translator__item') ||
      el.classList.contains('b-simple_episode__item') ||
      el.classList.contains('b-simple_season__item');
  }

  function asAjaxItem(el) {
    if (!el || !isSwitcherItem(el)) return el;
    if ((el.tagName || '').toLowerCase() !== 'a' || !el.parentNode) return el;
    var wasFocused = document.activeElement === el;
    var span = document.createElement('span');
    for (var i = 0; i < el.attributes.length; i++) {
      var attr = el.attributes[i];
      if (attr.name === 'href') continue;
      span.setAttribute(attr.name, attr.value);
    }
    span.innerHTML = el.innerHTML;
    if (span.tabIndex < 0) span.setAttribute('tabindex', '0');
    el.parentNode.replaceChild(span, el);
    if (wasFocused) {
      try { span.focus({ preventScroll: true }); } catch (e) {
        try { span.focus(); } catch (e2) { /* ignore */ }
      }
    }
    return span;
  }

  function clickAjaxItem(el) {
    var item = asAjaxItem(el);
    if (item && typeof item.click === 'function') item.click();
    return item;
  }

  function activeEpisodeInfo() {
    if (!RESUME.episode) return null;
    var ep = document.querySelector(RESUME.episode + '.active') ||
      document.querySelector(RESUME.episode + '.act');
    if (!ep) return null;
    var seasonAttr = RESUME.seasonAttr || 'data-season_id';
    var epAttr = RESUME.episodeAttr || 'data-episode_id';
    var season = ep.getAttribute(seasonAttr) || '';
    var episode = ep.getAttribute(epAttr) || '';
    return season && episode ? { season: season, episode: episode } : null;
  }

  function findEpisodeItem(info) {
    if (!info || !RESUME.episode) return null;
    var seasonAttr = RESUME.seasonAttr || 'data-season_id';
    var epAttr = RESUME.episodeAttr || 'data-episode_id';
    var items = document.querySelectorAll(RESUME.episode);
    for (var i = 0; i < items.length; i++) {
      if (items[i].getAttribute(seasonAttr) === String(info.season) &&
          items[i].getAttribute(epAttr) === String(info.episode)) {
        return items[i];
      }
    }
    return null;
  }

  // Клик по переводу (тап или OK с пульта) — как нативный диалог: запоминаем
  // позицию до смены потока и возвращаем её в новом. Для сериала сайт после
  // смены перевода перестраивает список серий и выбирает первую — сохраняем
  // и возвращаем ту же серию, иначе старое время применится к чужой серии.
  function clickSwitcherItem(el) {
    var isTranslator = !!(el && el.classList && el.classList.contains('b-translator__item'));
    var inactive = !!(el && el.classList && !el.classList.contains('active') &&
      !el.classList.contains('act') && !el.classList.contains('disabled'));
    if (isTranslator && inactive) {
      var video = findVideo();
      var time = video ? video.currentTime : 0;
      var wasPlaying = !!video && !video.paused && !video.ended;
      switchTranslatorItem(el, time, wasPlaying);
      return el;
    }
    clickAjaxItem(el);
    window.setTimeout(function () { sendCardMeta(true); }, 1200);
    return el;
  }

  function switcherItemFrom(target) {
    var el = target;
    while (el && el !== document.body) {
      if (isSwitcherItem(el)) return el;
      el = el.parentElement;
    }
    return null;
  }

  function switchTranslatorItem(el, time, wasPlaying) {
    var attr = RESUME.translatorAttr || 'data-translator_id';
    var translatorId = el.getAttribute(attr) || '';
    var translatorLabel = translatorRawLabel(el);
    var episode = activeEpisodeInfo();
    clickAjaxItem(el);
    if (episode) {
      restoreEpisodeAfterTranslator(translatorId, translatorLabel, episode, time, wasPlaying);
    } else {
      keepPlaybackPosition(time, true, wasPlaying);
    }
  }

  function restoreEpisodeAfterTranslator(translatorId, translatorLabel, episode, time, wasPlaying) {
    var started = Date.now();
    var stage = 'waitReady';
    var translatorKey = normKey(translatorLabel || '');
    function translatorActive() {
      return isTranslatorVariantActive(translatorId, translatorKey);
    }
    function tick() {
      if (Date.now() - started > 20000) {
        showOsd('Серия недоступна в этом переводе');
        return;
      }
      if (stage === 'waitReady') {
        var busy = document.querySelector(RESUME.translator + '.disabled') ||
          document.querySelector(RESUME.episode + '.disabled');
        if (!translatorActive() || busy) {
          window.setTimeout(tick, 250);
          return;
        }
        var item = findEpisodeItem(episode);
        if (!item) {
          if (Date.now() - started > 2500) {
            showOsd('Серия недоступна в этом переводе');
          } else {
            window.setTimeout(tick, 250);
          }
          return;
        }
        if (!item.classList.contains('active') && !item.classList.contains('act')) {
          clickAjaxItem(item);
          stage = 'waitEpisode';
          window.setTimeout(tick, 400);
          return;
        }
        keepPlaybackPosition(time, true, wasPlaying);
        return;
      }
      // Ждём, пока сайт применит выбранную серию и пересоберёт плеер.
      var item2 = findEpisodeItem(episode);
      var busy2 = document.querySelector(RESUME.episode + '.disabled');
      if (item2 && !busy2 && (item2.classList.contains('active') ||
          item2.classList.contains('act'))) {
        keepPlaybackPosition(time, true, wasPlaying);
        return;
      }
      if (Date.now() - started > 2500 && !item2) {
        showOsd('Серия недоступна в этом переводе');
        return;
      }
      window.setTimeout(tick, 250);
    }
    window.setTimeout(tick, 250);
  }

  function setTranslatorById(id, requestId, desiredPlaying, expectedLabel) {
    var attr = RESUME.translatorAttr || 'data-translator_id';
    var idStr = String(id == null ? '' : id);
    var wantedLabel = normKey(expectedLabel || '');
    var target = findTranslatorVariant(idStr, expectedLabel || '');
    if (!target) {
      var sameIdCount = translatorElementsById(idStr).length;
      postPlayerAction('translator', requestId, false,
        (sameIdCount > 0 && !wantedLabel) ? 'translator_ambiguous' : 'missing_translator', {
          translatorId: idStr
        });
      return false;
    }
    var targetLabel = translatorRawLabel(target);
    var targetKey = wantedLabel || translatorLabelKey(target);
    if (!targetKey) {
      postPlayerAction('translator', requestId, false, 'missing_translator', {
        translatorId: idStr
      });
      return false;
    }
    if (target.classList && target.classList.contains('disabled')) {
      postPlayerAction('translator', requestId, false, 'translator_disabled', {
        translatorId: idStr, label: targetLabel
      });
      return false;
    }
    if (isTranslatorVariantActive(idStr, targetKey)) {
      if (typeof desiredPlaying === 'boolean') {
        var va = mainVideoElement() || findVideo();
        if (va) {
          if (desiredPlaying && !sleepStopPending) {
            if (va.paused && !va.ended) { try { playPlayer(); } catch (e) { /* ignore */ } }
          } else if (!va.paused) {
            try { pausePlayer(); } catch (e2) { /* ignore */ }
          }
        }
      }
      postPlayerAction('translator', requestId, true, 'already_active', {
        translatorId: idStr,
        label: targetLabel,
        episodePreserved: true,
        position: true,
        alreadyActive: true
      });
      return true;
    }

    if (activeTranslatorOp && activeTranslatorOp.active) {
      activeTranslatorOp.cancelReason = 'superseded';
    }
    cancelResumeStabilization();
    var video0 = mainVideoElement() || findVideo();
    var targetTime = video0 ? Math.max(0, Number(video0.currentTime) || 0) : 0;
    var wasPlaying = typeof desiredPlaying === 'boolean'
      ? desiredPlaying
      : !!(video0 && !video0.paused && !video0.ended && !sleepStopPending);
    if (sleepStopPending) wasPlaying = false;
    var fromEpisode = currentEpisodeInfo();
    var hasEpisode = !!(fromEpisode && fromEpisode.season && fromEpisode.episode);
    var op = { active: true, requestId: String(requestId || ''), cancelReason: '' };
    activeTranslatorOp = op;
    pendingSeek = null;
    subtitleMenuCache = [];
    var started = Date.now();
    var stage = 'waitTranslator';
    var stageStarted = started;
    var attempts = 0;
    var seeks = 0;
    var confirmed = 0;
    var episodeClicked = false;

    function translatorBusy() {
      return !!document.querySelector(RESUME.translator + '.disabled');
    }
    function finish(ok, reason, extra) {
      if (!op.active) return;
      op.active = false;
      if (activeTranslatorOp === op) activeTranslatorOp = null;
      var actives = activeTranslatorElements();
      var active = actives.length === 1 ? actives[0] : null;
      var v = mainVideoElement() || findVideo();
      var epFinal = hasEpisode ? findEpisodeItem(fromEpisode) : null;
      var out = {
        translatorId: active ? (active.getAttribute(attr) || '') : idStr,
        label: active ? translatorRawLabel(active) : targetLabel,
        episodePreserved: !hasEpisode || (!!epFinal && isActiveItem(epFinal)),
        position: Math.abs((v ? Number(v.currentTime) || 0 : 0) - targetTime) <= 2.5,
        time: v ? Math.max(0, Number(v.currentTime) || 0) : 0,
        paused: v ? !!v.paused : true,
        playing: v ? (!v.paused && !v.ended) : false
      };
      if (extra) {
        for (var k in extra) {
          if (Object.prototype.hasOwnProperty.call(extra, k)) out[k] = extra[k];
        }
      }
      postPlayerAction('translator', op.requestId, ok, reason || '', out);
    }
    function cancelled() {
      if (!op.active) return true;
      if (op.cancelReason) { finish(false, op.cancelReason); return true; }
      if (sleepStopPending) { finish(false, 'sleep_stop'); return true; }
      if (Date.now() - started > 30000) { finish(false, 'timeout'); return true; }
      return false;
    }
    function schedule(ms) {
      window.setTimeout(tick, ms || 250);
    }
    function ensureDesiredPause(v) {
      if (wasPlaying && !sleepStopPending) {
        if (v.paused && !v.ended) { try { playPlayer(); } catch (e) { /* ignore */ } }
      } else if (!v.paused) {
        try { pausePlayer(); } catch (e2) { /* ignore */ }
      }
    }
    function tick() {
      if (!op.active) return;
      if (cancelled()) return;
      attempts++;
      if (attempts > 140) { finish(false, 'timeout'); return; }
      if (stage === 'waitTranslator') {
        if (translatorBusy()) { schedule(220); return; }
        // Подтверждаем именно выбранный вариант (ID+название): другой
        // элемент с тем же ID активным не считается.
        if (!isTranslatorVariantActive(idStr, targetKey)) {
          finish(false, 'switch_failed');
          return;
        }
        if (!hasEpisode) {
          stage = 'restorePosition';
          stageStarted = Date.now();
          seeks = 0;
          confirmed = 0;
          schedule(220);
          return;
        }
        stage = 'waitEpisode';
        stageStarted = Date.now();
        schedule(150);
        return;
      }
      if (stage === 'waitEpisode') {
        var epItem = findEpisodeItem(fromEpisode);
        if (!epItem) {
          if (Date.now() - stageStarted > 2400) {
            finish(false, 'episode_unavailable');
            return;
          }
          schedule(220);
          return;
        }
        if (!isActiveItem(epItem)) {
          if (!episodeClicked) {
            episodeClicked = true;
            try { clickAjaxItem(epItem); } catch (e3) {
              finish(false, 'episode_unavailable');
              return;
            }
          }
          if (Date.now() - stageStarted > 12000) {
            finish(false, 'episode_unavailable');
            return;
          }
          schedule(250);
          return;
        }
        if (translatorBusy() || document.querySelector(RESUME.episode + '.disabled')) {
          if (Date.now() - stageStarted > 12000) {
            finish(false, 'episode_unavailable');
            return;
          }
          schedule(250);
          return;
        }
        stage = 'restorePosition';
        stageStarted = Date.now();
        seeks = 0;
        confirmed = 0;
        schedule(220);
        return;
      }
      var v = mainVideoElement() || findVideo();
      if (!v) {
        if (Date.now() - stageStarted > 12000) { finish(false, 'video_lost'); return; }
        schedule(220);
        return;
      }
      if (v.readyState >= 1 && isFinite(v.duration) && v.duration > 0) {
        var diff = Math.abs((Number(v.currentTime) || 0) - targetTime);
        if (diff > 2.0 && seeks < 4) {
          seeks++;
          try { v.currentTime = targetTime; } catch (e4) { /* ignore */ }
          try { playerApi('seek', targetTime); } catch (e5) { /* ignore */ }
          if (!wasPlaying && !v.paused) {
            try { pausePlayer(); } catch (e6) { /* ignore */ }
          }
          schedule(320);
          return;
        }
        if (diff <= 2.0) {
          ensureDesiredPause(v);
          var stateOk = wasPlaying
            ? (!v.paused && !sleepStopPending)
            : !!v.paused;
          if (stateOk) {
            if (confirmed >= 1) {
              finish(true, 'switched', {
                quality: readQualityLabel()
              });
              return;
            }
            confirmed++;
          } else {
            confirmed = 0;
          }
        }
      }
      if (Date.now() - stageStarted > 20000) {
        finish(false, 'position_timeout');
        return;
      }
      schedule(260);
    }

    try {
      clickAjaxItem(target);
    } catch (e7) {
      finish(false, 'click_failed');
      return false;
    }
    window.setTimeout(tick, 220);
    return true;
  }

  function setTranslator(id) {
    // Совместимая обёртка: при дубле ID без названия вариант не угадываем.
    if (!RESUME.translator) return false;
    var byId = translatorElementsById(id);
    if (byId.length !== 1) return false;
    var el = byId[0];
    var label = translatorRawLabel(el);
    if (isTranslatorVariantActive(id, translatorLabelKey(el))) return true;
    return setTranslatorById(id, 'legacy-t-' + Date.now(), undefined, label);
  }

  // После смены перевода/качества плеер перезагружает поток с нуля.
  // Возвращаем позицию и состояние воспроизведения; ждём готовности
  // нового потока (1080p на слабых ТВ стартует не сразу).
  var pendingSeek = null;

  function keepPlaybackPosition(time, waitNewVideo, resumePlaying) {
    var sourceEl = waitNewVideo ? findVideo() : null;
    pendingSeek = {
      time: Math.max(0, Number(time) || 0),
      until: Date.now() + 60000,
      applied: 0,
      started: Date.now(),
      sourceEl: sourceEl,
      sourceSrc: sourceEl ? (sourceEl.currentSrc || sourceEl.src || '') : '',
      resumePlaying: resumePlaying !== false
    };
    window.setTimeout(tryPendingSeek, 500);
  }

  function findReloadedVideo(sourceEl) {
    if (!sourceEl) return findVideo();
    var videos = document.getElementsByTagName('video');
    // Сайт мог заменить элемент плеера на новый.
    for (var i = 0; i < videos.length; i++) {
      if (videos[i] === sourceEl) continue;
      if (videos[i].currentSrc || videos[i].readyState > 0) return videos[i];
    }
    if (sourceEl.isConnected !== false) {
      var src = sourceEl.currentSrc || sourceEl.src || '';
      // Чаще всего PlayerJS переиспользует тот же <video>, меняя поток (blob URL).
      if (src && src !== pendingSeek.sourceSrc) return sourceEl;
      // Если URL совпал, но элемент уже перезапущен с нуля — не ждём 15 секунд.
      if (sourceEl.readyState >= 1 && Date.now() - pendingSeek.started > 1500 &&
          Math.abs(sourceEl.currentTime - pendingSeek.time) > 5) {
        return sourceEl;
      }
    }
    // Старый плеер ещё не заменён и не перезапущен — ждём до 15 секунд.
    if (Date.now() - pendingSeek.started < 15000) return null;
    return findVideo();
  }

  function tryPendingSeek() {
    if (!pendingSeek) return;
    var video = findReloadedVideo(pendingSeek.sourceEl);
    if (video && video.readyState >= 1) {
      var diff = Math.abs(video.currentTime - pendingSeek.time);
      if (diff > 5 && pendingSeek.applied < 10) {
        try {
          video.currentTime = pendingSeek.time;
          playerApi('seek', pendingSeek.time);
        } catch (e) {
          /* ignore */
        }
        pendingSeek.applied++;
        updateTimeBadge();
        if (!pendingSeek.resumePlaying && !video.paused) pausePlayer();
      } else if (diff <= 5) {
        if (pendingSeek.resumePlaying) {
          if (video.paused) playPlayer();
        } else if (!video.paused) {
          pausePlayer();
        }
        if (diff <= 3) {
          pendingSeek = null;
          return;
        }
      }
    }
    if (pendingSeek && Date.now() < pendingSeek.until && pendingSeek.applied < 10) {
      window.setTimeout(tryPendingSeek, 600);
    } else {
      pendingSeek = null;
    }
  }

  function setVolume(percent) {
    var video = findVideo();
    if (!video) return false;
    var value = Math.max(0, Math.min(1, Number(percent) / 100));
    try {
      video.muted = false;
      video.volume = value;
    } catch (e) {
      /* ignore */
    }
    if (value > 0.01) lastAudibleVolume = value;
    playerApi('volume', value);
    return true;
  }

  function cleanQualityLabel(raw) {
    var text = String(raw == null ? '' : raw);
    text = text.replace(/<[^>]*>/g, ' ');
    return text.replace(/\s+/g, ' ').trim();
  }

  function normalizeComparable(raw) {
    return cleanQualityLabel(raw).toLowerCase();
  }

  function getQualityInfo() {
    var result = { valid: false, options: [], current: '' };
    try {
      if (!window.CDNPlayer || typeof CDNPlayer.api !== 'function') return result;
      var currentRaw = '';
      try { currentRaw = CDNPlayer.api('quality'); } catch (e) { currentRaw = ''; }
      result.current = cleanQualityLabel(currentRaw);
      var rawList = CDNPlayer.api('qualities');
      var list = [];
      if (Array.isArray(rawList)) list = rawList;
      else if (typeof rawList === 'string' && rawList.trim()) list = rawList.split(/[,;|]/);
      else return result;
      if (!list.length) return result;
      var options = [];
      for (var i = 0; i < list.length; i++) {
        if (typeof list[i] !== 'string') {
          return { valid: false, options: [], current: result.current };
        }
        var label = cleanQualityLabel(list[i]);
        if (!label) {
          return { valid: false, options: [], current: result.current };
        }
        options.push({
          index: i,
          label: label,
          premium: /pjs-prem-quality|prem-icon/i.test(list[i]),
          active: normalizeComparable(label) === normalizeComparable(result.current)
        });
      }
      result.valid = options.length > 0;
      result.options = options;
    } catch (e2) {
      result.valid = false;
      result.options = [];
    }
    return result;
  }

  function readQualityLabel() {
    try {
      if (!window.CDNPlayer || typeof CDNPlayer.api !== 'function') return '';
      return cleanQualityLabel(CDNPlayer.api('quality'));
    } catch (e) {
      return '';
    }
  }

  // Меняет качество по индексу подтверждённого списка PlayerJS, сохраняя
  // позицию/паузу/серию/перевод и подтверждая фактическое состояние.
  function setQualityByIndex(index, expectedLabel, requestId, desiredPlaying) {
    var info = getQualityInfo();
    var target = null;
    for (var i = 0; i < info.options.length; i++) {
      var opt = info.options[i];
      if (opt.index === index &&
          normalizeComparable(opt.label) === normalizeComparable(expectedLabel)) {
        target = opt;
        break;
      }
    }
    if (!info.valid || !target) {
      postPlayerAction('quality', requestId, false, 'quality_unavailable', {
        expected: cleanQualityLabel(expectedLabel),
        actual: info.current
      });
      return false;
    }
    if (activeQualityOp && activeQualityOp.active) activeQualityOp.cancelReason = 'superseded';
    cancelResumeStabilization();
    var v0 = mainVideoElement() || findVideo();
    var targetTime = v0 ? Math.max(0, Number(v0.currentTime) || 0) : 0;
    var wasPlaying = typeof desiredPlaying === 'boolean'
      ? desiredPlaying
      : !!(v0 && !v0.paused && !v0.ended && !sleepStopPending);
    if (sleepStopPending) wasPlaying = false;
    var startQuality = normalizeComparable(info.current);
    var op = { active: true, requestId: String(requestId || ''), cancelReason: '' };
    activeQualityOp = op;
    pendingSeek = null;
    var started = Date.now();
    var attempts = 0;
    var seeks = 0;
    var confirmed = 0;

    function finish(ok, reason) {
      if (!op.active) return;
      op.active = false;
      if (activeQualityOp === op) activeQualityOp = null;
      var v = mainVideoElement() || findVideo();
      var actual = readQualityLabel();
      postPlayerAction('quality', op.requestId, ok, reason || '', {
        expected: target.label,
        actual: actual,
        index: target.index,
        time: v ? Math.max(0, Number(v.currentTime) || 0) : 0,
        paused: v ? !!v.paused : true,
        position: Math.abs((v ? Number(v.currentTime) || 0 : 0) - targetTime) <= 2.5,
        playing: v ? (!v.paused && !v.ended) : false
      });
    }

    function restorePauseAfterSwitch() {
      var v = mainVideoElement() || findVideo();
      if (!v) return false;
      if (wasPlaying && !sleepStopPending) {
        if (v.paused && !v.ended) { try { playPlayer(); } catch (e) { /* ignore */ } }
      } else if (!v.paused) {
        try { pausePlayer(); } catch (e2) { /* ignore */ }
      }
      return true;
    }

    if (normalizeComparable(info.current) === normalizeComparable(target.label)) {
      if (typeof desiredPlaying === 'boolean') restorePauseAfterSwitch();
      finish(true, 'already_selected');
      return true;
    }

    try {
      window.CDNPlayer.api('quality', target.index);
    } catch (e3) {
      finish(false, 'api_error');
      return false;
    }

    function tick() {
      if (!op.active) return;
      if (op.cancelReason) { finish(false, op.cancelReason); return; }
      if (sleepStopPending) { finish(false, 'sleep_stop'); return; }
      if (Date.now() - started > 15000 || attempts > 55) {
        finish(false, 'timeout');
        return;
      }
      attempts++;
      var cur = normalizeComparable(readQualityLabel());
      var v = mainVideoElement() || findVideo();
      if (cur === normalizeComparable(target.label) && v && v.readyState >= 1 &&
          isFinite(v.duration) && v.duration > 0) {
        var diff = Math.abs((Number(v.currentTime) || 0) - targetTime);
        if (diff > 2.0 && seeks < 3) {
          seeks++;
          try { v.currentTime = targetTime; } catch (e4) { /* ignore */ }
          try { playerApi('seek', targetTime); } catch (e5) { /* ignore */ }
          if (!wasPlaying && !v.paused) {
            try { pausePlayer(); } catch (e6) { /* ignore */ }
          }
          window.setTimeout(tick, 350);
          return;
        }
        if (diff <= 2.0) {
          if (wasPlaying) {
            if (v.paused && !sleepStopPending) {
              try { playPlayer(); } catch (e7) { /* ignore */ }
            }
          } else if (!v.paused) {
            try { pausePlayer(); } catch (e8) { /* ignore */ }
          }
          var stateOk = wasPlaying
            ? (!v.paused && !sleepStopPending)
            : !!v.paused;
          if (stateOk) {
            if (confirmed >= 1) { finish(true, 'confirmed'); return; }
            confirmed++;
          } else {
            confirmed = 0;
          }
        }
      } else if (cur && cur !== startQuality &&
          cur !== normalizeComparable(target.label) && Date.now() - started > 2500) {
        finish(false, 'quality_mismatch');
        return;
      }
      window.setTimeout(tick, 280);
    }
    window.setTimeout(tick, 250);
    return true;
  }

  function setQuality(name, requestId, desiredPlaying) {
    var wanted = normalizeComparable(name);
    var info = getQualityInfo();
    var req = requestId || ('legacy-q-' + Date.now());
    if (!info.valid) {
      if (requestId) {
        postPlayerAction('quality', req, false, 'quality_unavailable', {
          expected: cleanQualityLabel(name), actual: info.current
        });
      }
      return false;
    }
    for (var i = 0; i < info.options.length; i++) {
      if (normalizeComparable(info.options[i].label) === wanted) {
        return setQualityByIndex(info.options[i].index, info.options[i].label, req, desiredPlaying);
      }
    }
    if (requestId) {
      postPlayerAction('quality', req, false, 'quality_unavailable', {
        expected: cleanQualityLabel(name), actual: info.current
      });
    }
    return false;
  }

  function keepControlsAwake() {
    var player = playerElement();
    var active = document.activeElement;
    if (!player || !active || active === player) return;
    if (!player.contains(active)) return;
    if (!active.getAttribute || !active.getAttribute('data-tv-control')) return;
    wakePlayerControls();
    enhancePlayerControls();
  }

  function controlItems() {
    var player = playerElement();
    if (!player) return [];
    var nodes = player.querySelectorAll('[data-tv-control]');
    var items = [];
    for (var i = 0; i < nodes.length; i++) {
      if (!isVisible(nodes[i])) continue;
      items.push(nodes[i]);
    }
    return items;
  }

  function refocusAfterMenu(previous, attempt) {
    var tries = typeof attempt === 'number' ? attempt : 3;
    var active = document.activeElement;
    if (active && active !== document.body && active.getAttribute &&
        active.getAttribute('data-tv-control')) {
      return;
    }

    enhancePlayerControls();
    var items = controlItems();
    var textItems = [];
    for (var i = 0; i < items.length; i++) {
      if ((items[i].innerText || '').trim()) textItems.push(items[i]);
    }

    var currentQuality = '';
    try {
      if (window.CDNPlayer && typeof CDNPlayer.api === 'function') {
        currentQuality = (CDNPlayer.api('quality') || '').replace(/<[^>]*>/g, '').trim();
      }
    } catch (e) { /* ignore */ }

    var target = null;
    if (currentQuality) {
      for (var j = 0; j < textItems.length; j++) {
        if ((textItems[j].innerText || '').trim() === currentQuality) {
          target = textItems[j];
          break;
        }
      }
    }

    var pool = textItems.length ? textItems : items;
    if (!target) {
      var best = null;
      for (var k = 0; k < pool.length; k++) {
        var rect = pool[k].getBoundingClientRect();
        var distance = Math.abs(rect.left - previous.left) + Math.abs(rect.top - previous.top);
        if (!best || distance < best.distance) best = { el: pool[k], distance: distance };
      }
      if (best) target = best.el;
    }

    if (target) {
      focusElement(target);
      return;
    }
    if (tries > 0) {
      window.setTimeout(function () { refocusAfterMenu(previous, tries - 1); }, 400);
    } else {
      var player = playerElement();
      if (player) focusElement(player);
    }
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
    var playing = isAnyVideoPlaying();
    if (playing === lastPlaybackState) return;
    lastPlaybackState = playing;
    postHostMessage({ type: 'playback', playing: playing });
  }

  function focusSearch() {
    var el = document.getElementById('search-field');
    if (!el) return false;
    try { window.scrollTo(0, 0); } catch (e) { /* ignore */ }
    focusElement(el);
    try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { /* ignore */ }
    return true;
  }

  /* ---------- Метаданные карточки, прогресс и «Продолжить» (FR-4, FR-11) ---------- */

  var RESUME = CONFIG.resume || {};
  var lastProgressSent = 0;
  var lastCardMetaKey = '';
  var resumeInProgress = false;
  var resumeEntry = null;
  var resumeGeneration = 0;
  var resumeTimers = [];
  var lastUserGestureAt = 0;

  function normText(value) {
    return String(value || '').replace(/\s+/g, ' ').trim();
  }

  function unsafeTitle(title) {
    var t = normText(title).toLowerCase();
    if (!t) return true;
    var markers = [
      'проверяем, что вы не бот', 'проверка браузера', 'checking your browser',
      'just a moment', 'ddos-guard', 'attention required', 'access denied'
    ];
    for (var i = 0; i < markers.length; i++) {
      if (t.indexOf(markers[i]) >= 0) return true;
    }
    return false;
  }

  function findPostElement() {
    var selectors = [];
    if (RESUME.contentId) selectors.push(RESUME.contentId);
    selectors.push('[data-post_id]', 'input[name="post_id"]', '#post_id');
    for (var s = 0; s < selectors.length; s++) {
      var el = null;
      try { el = document.querySelector(selectors[s]); } catch (e) { el = null; }
      if (!el) continue;
      var id = el.getAttribute('data-post_id') || el.value || el.getAttribute('value') || '';
      id = normText(id);
      if (id && /^[A-Za-z0-9_-]{1,64}$/.test(id)) return { el: el, id: id };
    }
    return null;
  }

  function pageTitle() {
    var selectors = ['.b-post__title', 'h1', 'meta[property="og:title"]'];
    for (var i = 0; i < selectors.length; i++) {
      var el = null;
      try { el = document.querySelector(selectors[i]); } catch (e) { el = null; }
      if (!el) continue;
      var text = el.tagName === 'META' ? el.getAttribute('content') : el.innerText;
      text = normText(text);
      if (text) return text.slice(0, 200);
    }
    return normText(document.title).slice(0, 200);
  }

  function pageYear() {
    try {
      var lnk = document.querySelector('.b-post__info a[href*="/year/"]');
      if (lnk) {
        var m = normText(lnk.innerText || lnk.textContent).match(/\b(18|19|20)\d{2}\b/);
        if (m) return Number(m[0]);
      }
      var info = document.querySelector('.b-post__info');
      if (info) {
        var t = normText(info.innerText || info.textContent);
        var m2 = t.match(/\b(18|19|20)\d{2}\b/);
        if (m2) return Number(m2[0]);
      }
    } catch (e) { /* ignore */ }
    var urlMatch = location.pathname.match(/-((?:18|19|20)\d{2})\.html$/);
    return urlMatch ? Number(urlMatch[1]) : '';
  }

  function pagePoster() {
    var selectors = [
      'meta[property="og:image"]', 'meta[name="twitter:image"]',
      '.b-post__poster img', '.b-sidecover img', '.b-post__infotable_left img'
    ];
    for (var i = 0; i < selectors.length; i++) {
      var el = null;
      try { el = document.querySelector(selectors[i]); } catch (e) { el = null; }
      if (!el) continue;
      var raw = el.tagName === 'META'
        ? el.getAttribute('content')
        : (el.getAttribute('src') || el.getAttribute('data-src') || '');
      raw = normText(raw);
      if (!raw || /^data:/i.test(raw)) continue;
      try {
        var u = new URL(raw, location.href);
        if (u.protocol === 'https:') return u.href;
      } catch (e) { /* ignore */ }
    }
    return '';
  }

  function isActiveItem(el) {
    return !!(el && el.classList &&
      (el.classList.contains('active') || el.classList.contains('act')));
  }

  function activeTranslatorItem() {
    if (!RESUME.translator) return null;
    return document.querySelector(RESUME.translator + '.active') ||
      document.querySelector(RESUME.translator + '.act');
  }

  function activeEpisodeItem() {
    if (!RESUME.episode) return null;
    return document.querySelector(RESUME.episode + '.active') ||
      document.querySelector(RESUME.episode + '.act');
  }

  function translatorAttrName() {
    return RESUME.translatorAttr || 'data-translator_id';
  }

  function translatorNameOf(el) {
    if (!el) return '';
    var name = normText(el.innerText || el.textContent).slice(0, 120);
    if (/^\d+$/.test(name)) return '';
    return name;
  }

  function collectCardMeta() {
    if (!TITLE_PAGE.test(location.pathname)) return null;
    var title = pageTitle();
    if (unsafeTitle(title)) return null;
    var post = findPostElement();
    var translator = activeTranslatorItem();
    var episode = activeEpisodeItem();
    var year = pageYear();
    var poster = pagePoster();
    return {
      url: location.href,
      title: title,
      content_id: post ? post.id : '',
      kind: location.pathname.split('/')[1] || '',
      season: episode && RESUME.seasonAttr ? (episode.getAttribute(RESUME.seasonAttr) || '') : '',
      episode: episode && RESUME.episodeAttr ? (episode.getAttribute(RESUME.episodeAttr) || '') : '',
      translator: translator && RESUME.translatorAttr
        ? (translator.getAttribute(translatorAttrName()) || '') : '',
      translator_name: translatorNameOf(translator),
      poster: poster,
      year: year || ''
    };
  }

  function sendCardMeta(force) {
    var meta = collectCardMeta();
    if (!meta) return;
    var key = [meta.url, meta.title, meta.content_id, meta.kind, meta.season,
      meta.episode, meta.translator, meta.poster, meta.year].join('|');
    if (!force && key === lastCardMetaKey) return;
    lastCardMetaKey = key;
    meta.type = 'cardMeta';
    postHostMessage(meta);
  }

  function scheduleCardMeta() {
    var delays = [0, 350, 900, 1800, 3500];
    for (var i = 0; i < delays.length; i++) {
      window.setTimeout(function () { sendCardMeta(false); }, delays[i]);
    }
  }

  function activeSubtitleTrackInfo() {
    var subs = subtitleTracksSync();
    for (var i = 0; i < subs.tracks.length; i++) {
      if (subs.tracks[i].active) return subs.tracks[i];
    }
    return null;
  }

  function collectProgress() {
    var video = mainVideoElement() || findVideo();
    if (!video) return null;
    var meta = collectCardMeta();
    if (!meta) return null;

    var subtitle = '';
    try {
      var activeSub = activeSubtitleTrackInfo();
      if (activeSub) subtitle = (activeSub.language || '') + '|' + (activeSub.label || '');
    } catch (e) { /* ignore */ }

    return {
      url: location.href,
      title: meta.title.slice(0, 120),
      content_id: meta.content_id,
      kind: meta.kind,
      season: meta.season,
      episode: meta.episode,
      translator: meta.translator,
      translator_name: meta.translator_name,
      poster: meta.poster,
      year: meta.year,
      subtitle: subtitle,
      time: Math.floor(video.currentTime || 0),
      duration: Math.floor(video.duration || 0),
      ended: !!video.ended
    };
  }

  function sendProgress(force) {
    if (resumeInProgress) return;
    if (!TITLE_PAGE.test(location.pathname)) return;

    var now = Date.now();
    if (!force && now - lastProgressSent < 5000) return;

    var data = collectProgress();
    if (!data) return;
    if (!force && data.time < 1) return;
    if (data.time <= 0) return;

    lastProgressSent = now;
    data.type = 'progress';
    postHostMessage(data);
  }

  function findEpisodeItem(entry) {
    var selector = RESUME.episode;
    if (!selector || !entry || !entry.season || !entry.episode) return null;
    var seasonAttr = RESUME.seasonAttr || 'data-season_id';
    var episodeAttr = RESUME.episodeAttr || 'data-episode_id';
    var items = document.querySelectorAll(selector);
    for (var i = 0; i < items.length; i++) {
      if (items[i].getAttribute(seasonAttr) === String(entry.season) &&
          items[i].getAttribute(episodeAttr) === String(entry.episode)) {
        return items[i];
      }
    }
    return null;
  }

  function findTranslatorItem(id, expectedLabel) {
    if (!RESUME.translator || !id) return null;
    return findTranslatorVariant(id, expectedLabel);
  }

  function applySubtitle(entry, video) {
    if (!entry || !entry.subtitle) return;
    var parts = String(entry.subtitle).split('|');
    var language = parts[0] || '';
    var label = parts[1] || '';
    if (!language && !label) return;
    var generation = resumeGeneration;
    var attempts = 0;
    function tryTrack() {
      if (generation !== resumeGeneration) return;
      var current = video && video.textTracks && video.textTracks.length ? video : findVideo();
      var tracks = (current && current.textTracks) || [];
      for (var i = 0; i < tracks.length; i++) {
        var track = tracks[i];
        if ((track.language || '') === language && (track.label || '') === label) {
          try { track.mode = 'showing'; } catch (e) { /* ignore */ }
          return;
        }
      }
      // PlayerJS DOM-дорожки: ищем точное совпадение языка/подписи в текущем списке.
      var pjs = subtitleTracksSync();
      var wantedLabel = label || '';
      var wantedLang = normalizeLanguageCode(language);
      if (pjs.pjsSupported) {
        var found = null;
        for (var p = 0; p < pjs.pjs.length; p++) {
          var tr = pjs.pjs[p];
          if (wantedLabel && normKey(tr.label) === normKey(wantedLabel)) { found = tr; break; }
          if (!wantedLabel && wantedLang && tr.language === wantedLang) { found = tr; break; }
        }
        if (found) {
          setSubtitleChoice({ mode: 'track', source: 'playerjs', id: found.id, label: found.label }, 'resume-sub-' + Date.now(), false);
          return;
        }
      }
      if (++attempts <= 3) window.setTimeout(tryTrack, 600);
    }
    tryTrack();
  }

  function clearResumeTimers() {
    for (var i = 0; i < resumeTimers.length; i++) {
      try { window.clearTimeout(resumeTimers[i]); } catch (e) { /* ignore */ }
    }
    resumeTimers = [];
  }

  function scheduleResume(generation, fn, ms) {
    var id = window.setTimeout(function () {
      if (generation !== resumeGeneration) return;
      fn();
    }, ms);
    resumeTimers.push(id);
    return id;
  }

  function postResumeStatus(ok, reason, extra) {
    var payload = {
      type: 'resumeStatus',
      ok: !!ok,
      reason: reason || '',
      url: location.href
    };
    if (extra) {
      for (var k in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, k)) payload[k] = extra[k];
      }
    }
    postHostMessage(payload);
  }

  function cancelResumeInternal() {
    resumeGeneration++;
    clearResumeTimers();
    resumeInProgress = false;
    resumeEntry = null;
  }

  function samePathAsEntry(entryUrl) {
    try {
      var u = new URL(entryUrl, location.href);
      var a = (location.pathname || '/').replace(/\/+$/, '') || '/';
      var b = (u.pathname || '/').replace(/\/+$/, '') || '/';
      return a === b;
    } catch (e) {
      return false;
    }
  }

  function waitForResume(generation, finder, timeoutMs, onFound, onMissing) {
    var started = Date.now();
    function attempt() {
      if (generation !== resumeGeneration) return;
      var found = finder();
      if (found) { onFound(found); return; }
      if (Date.now() - started >= timeoutMs) { onMissing(); return; }
      scheduleResume(generation, attempt, 250);
    }
    attempt();
  }

  function tvResume(entry, rewindSeconds) {
    if (!entry || !entry.url) return false;
    if (!TITLE_PAGE.test(location.pathname)) return false;
    if (!samePathAsEntry(entry.url)) return false;

    cancelPlayerActions('resume');
    cancelResumeInternal();
    resumeStabilizeCancelled = false;
    var generation = resumeGeneration;
    resumeEntry = entry;
    resumeInProgress = true;
    var target = Math.max(0, (Number(entry.time) || 0) - (Number(rewindSeconds) || 0));
    var finished = false;
    var applyAttempts = 0;

    function fail(reason) {
      if (generation !== resumeGeneration || finished) return;
      finished = true;
      resumeInProgress = false;
      clearResumeTimers();
      postResumeStatus(false, reason || 'failed');
      resumeEntry = null;
    }

    function applyTime(video) {
      try { video.currentTime = target; } catch (e) { /* ignore */ }
      try { playerApi('seek', target); } catch (e) { /* ignore */ }
      try { playPlayer(); } catch (e) { /* ignore */ }
    }

    function afterApplied(video) {
      if (generation !== resumeGeneration || finished) return;
      applySubtitle(entry, video);
      finished = true;
      resumeInProgress = false;
      postResumeStatus(true, 'applied', {
        position: Math.floor(video.currentTime || 0),
        target: target
      });
      // Сайт может перезагрузить поток и сбросить позицию: удерживаем цель ~10 с.
      var until = Date.now() + 10000;
      function stabilize() {
        if (generation !== resumeGeneration) return;
        if (resumeStabilizeCancelled) {
          clearResumeTimers();
          lastProgressSent = 0;
          resumeEntry = null;
          return;
        }
        var current = findVideo();
        if (current) {
          if (Math.abs((current.currentTime || 0) - target) > 8) applyTime(current);
          else if (current.paused) { try { playPlayer(); } catch (e) { /* ignore */ } }
        }
        if (Date.now() < until) scheduleResume(generation, stabilize, 700);
        else {
          clearResumeTimers();
          lastProgressSent = 0;
          resumeEntry = null;
          // sendProgress сам откажется сохранять нулевую позицию.
          sendProgress(true);
        }
      }
      stabilize();
    }

    function waitVideoAndApply() {
      if (generation !== resumeGeneration) return;
      waitForResume(
        generation,
        function () {
          var v = findVideo();
          if (v && v.readyState >= 1 && isFinite(v.duration) && v.duration > 0) return v;
          return null;
        },
        20000,
        function (video) {
          applyTime(video);
          scheduleResume(generation, function checkSeek() {
            if (generation !== resumeGeneration || finished) return;
            var cur = findVideo();
            if (!cur) { fail('video_lost'); return; }
            var diff = Math.abs((cur.currentTime || 0) - target);
            if (diff > 5 && applyAttempts < 2 && !cur.seeking) {
              applyAttempts++;
              applyTime(cur);
              scheduleResume(generation, checkSeek, 800);
              return;
            }
            if (diff > 5 && applyAttempts < 4 && !cur.seeking) {
              applyAttempts++;
              applyTime(cur);
              scheduleResume(generation, checkSeek, 800);
              return;
            }
            afterApplied(cur);
          }, 800);
        },
        function () { fail('timeout'); }
      );
    }

    function proceedEpisode() {
      if (generation !== resumeGeneration) return;
      if (!entry.season || !entry.episode) { waitVideoAndApply(); return; }
      waitForResume(
        generation,
        function () { return findEpisodeItem(entry); },
        7000,
        function (episode) {
          if (isActiveItem(episode)) { waitVideoAndApply(); return; }
          try { clickAjaxItem(episode); } catch (e) { /* ignore */ }
          waitForResume(
            generation,
            function () {
              var cur = findEpisodeItem(entry);
              return cur && isActiveItem(cur) ? cur : null;
            },
            9000,
            function () { waitVideoAndApply(); },
            function () { fail('episode_failed'); }
          );
        },
        function () { fail('missing_episode'); }
      );
    }

    function proceedTranslator() {
      if (generation !== resumeGeneration) return;
      if (!entry.translator) { proceedEpisode(); return; }
      var tId = String(entry.translator);
      var tLabel = entry.translator_name || entry.translatorName || '';
      waitForResume(
        generation,
        function () { return findTranslatorItem(tId, tLabel); },
        7000,
        function (translator) {
          var targetKey = translatorLabelKey(translator);
          if (isTranslatorVariantActive(tId, targetKey)) {
            proceedEpisode();
            return;
          }
          try { clickAjaxItem(translator); } catch (e) { /* ignore */ }
          waitForResume(
            generation,
            function () {
              return isTranslatorVariantActive(tId, targetKey) ? translator : null;
            },
            9000,
            function () { proceedEpisode(); },
            function () { fail('translator_failed'); }
          );
        },
        function () { fail('missing_translator'); }
      );
    }

    var globalTimer = window.setTimeout(function () {
      if (generation === resumeGeneration && !finished) fail('timeout');
    }, 25000);
    resumeTimers.push(globalTimer);
    proceedTranslator();
    return true;
  }

  function startOver() {
    cancelPlayerActions('start_over');
    cancelResumeStabilization();
    cancelResumeInternal();
    resumeInProgress = false;
    lastProgressSent = 0;
    sleepStopPending = false;
    mainEndedSignature = '';
    postHostMessage({ type: 'userPlay', url: location.href });
    var generation = resumeGeneration;
    var started = Date.now();
    function apply() {
      if (generation !== resumeGeneration) return;
      var video = findVideo();
      if (video && video.readyState >= 1) {
        try { video.currentTime = 0; } catch (e) { /* ignore */ }
        try { playerApi('seek', 0); } catch (e) { /* ignore */ }
        try { playPlayer(); } catch (e) { /* ignore */ }
        return;
      }
      if (Date.now() - started >= 15000) return;
      scheduleResume(generation, apply, 300);
    }
    apply();
  }

  /* ---------- Таймер сна (FR-18) и автопереход серий (FR-19) ---------- */

  function cancelSiteNextOverlay() {
    try {
      if (window.sof && window.sof.tv && typeof window.sof.tv.cancelNextEpisode === 'function') {
        window.sof.tv.cancelNextEpisode();
      }
    } catch (e) { /* ignore */ }
    var ids = ['play-next-episode', 'play-next-episode-loader', 'player-ne-fix-styles'];
    for (var i = 0; i < ids.length; i++) {
      var el = document.getElementById(ids[i]);
      if (el && el.parentNode) el.parentNode.removeChild(el);
    }
  }

  function blockSiteAutoNext() {
    try {
      if (window.sof && window.sof.tv) {
        if (!window.sof.tv.__tvOriginalPlayNextEpisode) {
          window.sof.tv.__tvOriginalPlayNextEpisode = window.sof.tv.playNextEpisode;
        }
        window.sof.tv.playNextEpisode = function () {
          cancelSiteNextOverlay();
          return false;
        };
        window.__tvSiteAutoNextBlocked = true;
      }
    } catch (e) { /* ignore */ }
    if (!siteNextObserver && document.body) {
      try {
        siteNextObserver = new MutationObserver(function () {
          if (document.getElementById('play-next-episode') ||
              document.getElementById('play-next-episode-loader') ||
              document.getElementById('player-ne-fix-styles')) {
            cancelSiteNextOverlay();
          }
        });
        siteNextObserver.observe(document.body, { childList: true, subtree: true });
      } catch (e) {
        siteNextObserver = null;
      }
    }
    cancelSiteNextOverlay();
  }

  function sleepStop() {
    cancelPlayerActions('sleep_stop');
    cancelResumeStabilization();
    cancelResumeInternal();
    pendingSeek = null;
    cancelEpisodeTransition('sleep_stop');
    cancelSiteNextOverlay();
    sleepStopPending = true;
    sleepStopAt = Date.now();
    var video = mainVideoElement() || findVideo();
    if (video) {
      try { if (!video.paused) pausePlayer(); } catch (e) { /* ignore */ }
      try { video.pause(); } catch (e) { /* ignore */ }
    }
    showOsd('Таймер сна: пауза');
    return video ? '1' : '0';
  }

  function clearSleepStop() {
    sleepStopPending = false;
    sleepStopAt = 0;
  }

  function enforceSleepStop(event) {
    var video = event && event.target;
    if (!isMainVideoTarget(video)) return;
    if (!sleepStopPending) return;
    if (event.type === 'play' && Date.now() - lastUserGestureAt < 1800) {
      sleepStopPending = false;
      return;
    }
    if (!video.paused) {
      try { pausePlayer(); } catch (e) { /* ignore */ }
      try { video.pause(); } catch (e) { /* ignore */ }
    }
  }

  function episodeRefFromItem(el) {
    if (!el || !el.getAttribute) return null;
    var seasonAttr = RESUME.seasonAttr || 'data-season_id';
    var episodeAttr = RESUME.episodeAttr || 'data-episode_id';
    var season = String(el.getAttribute(seasonAttr) || '').trim();
    var episode = String(el.getAttribute(episodeAttr) || '').trim();
    if (!season || !episode) return null;
    return {
      season: season,
      episode: episode,
      label: normText(el.innerText || el.textContent).slice(0, 80),
      disabled: !!(el.classList && el.classList.contains('disabled'))
    };
  }

  function allEpisodeItemsInOrder() {
    if (!RESUME.episode) return [];
    var nodes = [];
    try { nodes = document.querySelectorAll(RESUME.episode); } catch (e) { nodes = []; }
    var out = [];
    for (var i = 0; i < nodes.length; i++) {
      if (episodeRefFromItem(nodes[i])) out.push(nodes[i]);
    }
    return out;
  }

  function currentEpisodeInfo() {
    var el = activeEpisodeItem();
    var ref = episodeRefFromItem(el);
    if (!ref) return null;
    var tr = activeTranslatorItem();
    var tattr = translatorAttrName();
    return {
      season: ref.season,
      episode: ref.episode,
      label: ref.label,
      translator: tr ? (tr.getAttribute(tattr) || '') : '',
      translatorName: translatorNameOf(tr)
    };
  }

  function currentEpisodeIndex(items) {
    var active = activeEpisodeItem();
    var ar = episodeRefFromItem(active);
    if (!ar) return -1;
    for (var i = 0; i < items.length; i++) {
      var r = episodeRefFromItem(items[i]);
      if (r && r.season === ar.season && r.episode === ar.episode) return i;
    }
    return -1;
  }

  function isFirstEpisodeOfSeason(items, index) {
    var ref = episodeRefFromItem(items[index]);
    if (!ref) return false;
    for (var i = 0; i < index; i++) {
      var r = episodeRefFromItem(items[i]);
      if (r && r.season === ref.season) return false;
    }
    return true;
  }

  function isLastEpisodeOfSeason(items, index) {
    var ref = episodeRefFromItem(items[index]);
    if (!ref) return false;
    for (var i = index + 1; i < items.length; i++) {
      var r = episodeRefFromItem(items[i]);
      if (r && r.season === ref.season) return false;
    }
    return true;
  }

  function nextEpisodeInfo() {
    var items = allEpisodeItemsInOrder();
    var idx = currentEpisodeIndex(items);
    if (idx < 0 || idx + 1 >= items.length) return null;
    var cur = episodeRefFromItem(items[idx]);
    var next = episodeRefFromItem(items[idx + 1]);
    if (!cur || !next || next.disabled) return null;
    if (next.season === cur.season) {
      if (next.episode === cur.episode) return null;
      return { season: next.season, episode: next.episode, label: next.label, kind: 'episode' };
    }
    if (!isLastEpisodeOfSeason(items, idx) || !isFirstEpisodeOfSeason(items, idx + 1)) return null;
    return { season: next.season, episode: next.episode, label: next.label, kind: 'season' };
  }

  function prevEpisodeInfo() {
    var items = allEpisodeItemsInOrder();
    var idx = currentEpisodeIndex(items);
    if (idx <= 0) return null;
    var cur = episodeRefFromItem(items[idx]);
    var prev = episodeRefFromItem(items[idx - 1]);
    if (!cur || !prev || prev.disabled) return null;
    if (prev.season === cur.season) {
      if (prev.episode === cur.episode) return null;
      return { season: prev.season, episode: prev.episode, label: prev.label, kind: 'episode' };
    }
    if (!isFirstEpisodeOfSeason(items, idx) || !isLastEpisodeOfSeason(items, idx - 1)) return null;
    return { season: prev.season, episode: prev.episode, label: prev.label, kind: 'season' };
  }

  function findEpisodeElement(season, episode) {
    var items = allEpisodeItemsInOrder();
    for (var i = 0; i < items.length; i++) {
      var r = episodeRefFromItem(items[i]);
      if (r && r.season === String(season) && r.episode === String(episode)) return items[i];
    }
    return null;
  }

  function postEpisodeTransitionResult(requestId, ok, reason, st, extra) {
    var payload = {
      type: 'episodeTransition',
      ok: !!ok,
      reason: reason || '',
      requestId: requestId || '',
      mode: st ? st.mode : '',
      url: location.href
    };
    if (st) {
      payload.from = st.from;
      payload.target = st.target;
    }
    if (extra) {
      for (var k in extra) {
        if (Object.prototype.hasOwnProperty.call(extra, k)) payload[k] = extra[k];
      }
    }
    postHostMessage(payload);
  }

  function finishEpisodeTransition(ok, reason, extra) {
    var st = episodeTransition;
    if (!st.active) return;
    episodeTransition = {
      active: false, requestId: '', startedAt: 0, cancelReason: '',
      target: null, from: null, mode: '', autoplay: true, confirmedAt: 0
    };
    if (!ok && reason !== 'sleep_stop') {
      var msg = 'Не удалось перейти к следующей серии';
      if (reason === 'translator_changed' || reason === 'translator_unavailable') {
        msg = 'Перевод недоступен для следующей серии';
      } else if (reason === 'no_target' || reason === 'no_episode' || reason === 'stale') {
        msg = 'Соседняя серия не найдена';
      } else if (reason === 'busy') {
        msg = 'Переход уже выполняется';
      } else if (reason === 'cancelled') {
        msg = 'Переход отменён';
      }
      showOsd(msg);
    }
    postEpisodeTransitionResult(st.requestId, ok, reason, st, extra);
  }

  function cancelEpisodeTransition(reason) {
    if (episodeTransition.active) {
      episodeTransition.cancelReason = reason || 'cancelled';
    }
  }

  function pollEpisodeTransition() {
    var st = episodeTransition;
    if (!st.active) return;
    if (st.cancelReason) {
      finishEpisodeTransition(false, st.cancelReason);
      return;
    }
    if (sleepStopPending) {
      finishEpisodeTransition(false, 'sleep_stop');
      return;
    }
    if (Date.now() - st.startedAt > 12000) {
      finishEpisodeTransition(false, 'timeout');
      return;
    }
    var active = activeEpisodeItem();
    var ar = episodeRefFromItem(active);
    var tr = activeTranslatorItem();
    var tid = tr ? (tr.getAttribute(translatorAttrName()) || '') : '';
    var targetActive = !!(ar && active && isActiveItem(active) &&
      ar.season === String(st.target.season) && ar.episode === String(st.target.episode));
    if (targetActive) {
      if (st.from.translator && String(tid) !== String(st.from.translator)) {
        finishEpisodeTransition(false, 'translator_changed');
        return;
      }
      if (active.classList && active.classList.contains('disabled')) {
        window.setTimeout(pollEpisodeTransition, 180);
        return;
      }
      pendingSeek = null;
      sendCardMeta(true);
      scheduleCardMeta();
      var video = mainVideoElement() || findVideo();
      if (st.autoplay) {
        if (!st.confirmedAt) {
          st.confirmedAt = Date.now();
          if (video) {
            try {
              if (video.paused) {
                var p = video.play();
                if (p && p.catch) p.catch(function () {});
              }
            } catch (e) { /* ignore */ }
            try { playPlayer(); } catch (e2) { /* ignore */ }
          }
          window.setTimeout(pollEpisodeTransition, 350);
          return;
        }
        if (video && video.paused && Date.now() - st.confirmedAt < 2500) {
          try { playPlayer(); } catch (e) { /* ignore */ }
          window.setTimeout(pollEpisodeTransition, 350);
          return;
        }
      }
      finishEpisodeTransition(true, 'switched', {
        to: currentEpisodeInfo(),
        translatorPreserved: !st.from.translator || String(tid) === String(st.from.translator),
        playing: !!(video && !video.paused)
      });
      return;
    }
    window.setTimeout(pollEpisodeTransition, 180);
  }

  function requestEpisodeTransition(params) {
    params = params || {};
    cancelPlayerActions('episode_change');
    cancelResumeStabilization();
    var requestId = String(params.requestId || '');
    var mode = String(params.mode || 'next');
    if (!TITLE_PAGE.test(location.pathname)) {
      postEpisodeTransitionResult(requestId, false, 'no_episode', null, null);
      return true;
    }
    if (episodeTransition.active) {
      postEpisodeTransitionResult(requestId, false, 'busy', null, null);
      return true;
    }
    if (sleepStopPending) {
      postEpisodeTransitionResult(requestId, false, 'sleep_stop', null, null);
      return true;
    }
    cancelResumeInternal();
    pendingSeek = null;
    cancelSiteNextOverlay();
    var from = currentEpisodeInfo();
    if (!from) {
      postEpisodeTransitionResult(requestId, false, 'no_episode', null, null);
      return true;
    }
    var target = null;
    if (mode === 'next') {
      target = nextEpisodeInfo();
    } else if (mode === 'prev') {
      target = prevEpisodeInfo();
    } else if (mode === 'auto') {
      var expected = nextEpisodeInfo();
      if (expected &&
          String(expected.season) === String(params.season || '') &&
          String(expected.episode) === String(params.episode || '')) {
        target = expected;
      }
    }
    if (!target) {
      postEpisodeTransitionResult(requestId, false, 'no_target', null, null);
      return true;
    }
    var itemEl = findEpisodeElement(target.season, target.episode);
    if (!itemEl) {
      postEpisodeTransitionResult(requestId, false, 'no_episode', null, null);
      return true;
    }
    episodeTransition = {
      active: true, requestId: requestId, startedAt: Date.now(), cancelReason: '',
      target: target, from: from, mode: mode, autoplay: params.autoplay !== false,
      confirmedAt: 0
    };
    try {
      clickAjaxItem(itemEl);
    } catch (e) {
      finishEpisodeTransition(false, 'click_failed');
      return true;
    }
    window.setTimeout(pollEpisodeTransition, 180);
    return true;
  }

  function mainEndedData(video) {
    var data = collectProgress();
    if (!data) return null;
    data.type = 'mainEnded';
    data.mainVideo = true;
    data.ended = !!(video && video.ended);
    data.current = currentEpisodeInfo();
    data.next = nextEpisodeInfo();
    data.prev = prevEpisodeInfo();
    data.episodic = !!data.current;
    data.sleepStopped = sleepStopPending;
    data.transitioning = episodeTransition.active;
    data.signature = [
      location.href, data.season, data.episode, data.translator,
      video ? (video.currentSrc || video.src || '') : ''
    ].join('|');
    return data;
  }

  function handleMainVideoEnded(event) {
    var video = event && event.target;
    if (!isMainVideoTarget(video)) return;
    if (!video.ended) return;
    if (episodeTransition.active) return;
    cancelSiteNextOverlay();
    window.setTimeout(cancelSiteNextOverlay, 200);
    window.setTimeout(cancelSiteNextOverlay, 900);
    window.setTimeout(cancelSiteNextOverlay, 2500);
    var data = mainEndedData(video);
    if (!data) return;
    var signature = data.signature || '';
    if (signature && signature === mainEndedSignature && Date.now() - mainEndedAt < 60000) return;
    mainEndedSignature = signature;
    mainEndedAt = Date.now();
    postHostMessage(data);
  }

  function markUserGesture() {
    lastUserGestureAt = Date.now();
  }
  document.addEventListener('touchstart', markUserGesture, true);
  document.addEventListener('click', markUserGesture, true);
  document.addEventListener('keydown', markUserGesture, true);
  document.addEventListener('play', function (event) {
    var target = event.target;
    if (!target || String(target.tagName || '').toLowerCase() !== 'video') return;
    if (Date.now() - lastUserGestureAt < 1800) {
      postHostMessage({ type: 'userPlay', url: location.href });
    }
  }, true);
  document.addEventListener('play', enforceSleepStop, true);
  document.addEventListener('playing', enforceSleepStop, true);
  document.addEventListener('loadedmetadata', enforceSleepStop, true);
  document.addEventListener('canplay', enforceSleepStop, true);
  document.addEventListener('play', function (event) {
    var target = event.target;
    if (isMainVideoTarget(target) && !target.ended) {
      mainEndedSignature = '';
    }
  }, true);
  document.addEventListener('ended', handleMainVideoEnded, true);

  function enhanceTitleControls() {
    if (!TITLE_PAGE.test(location.pathname)) return;
    // Сайт ставит переводам и сериям tabindex=-1: для мыши норм, а с пульта
    // они недостижимы пространственной навигацией вообще. Делаем их
    // обычными фокусируемыми элементами (клик по ним — штатный у сайта).
    var selectors = ['.b-translator__item', '.b-simple_episode__item'];
    for (var s = 0; s < selectors.length; s++) {
      var nodes = document.querySelectorAll(selectors[s]);
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i].tabIndex < 0) nodes[i].setAttribute('tabindex', '0');
      }
    }
    // Правая колонка с таблицей информации целиком исключена из навигации
    // с пульта (ссылки по-прежнему нажимаются касанием).
    var rightBox = document.querySelector('.b-post__infotable_right');
    if (rightBox) {
      rightBox.setAttribute('tabindex', '-1');
      var rightLinks = rightBox.querySelectorAll('a[href]');
      for (var r = 0; r < rightLinks.length; r++) {
        rightLinks[r].setAttribute('tabindex', '-1');
      }
    }
    var infoTable = document.querySelector('.b-post__info');
    if (infoTable) infoTable.removeAttribute('data-tv-macro-desc');
    // Стоп описания — блок с синопсисом (.b-post__description) целиком;
    // если его нет, стопом остаётся таблица информации.
    var descBox = descStopEl();
    if (descBox) {
      descBox.setAttribute('tabindex', '0');
      descBox.setAttribute('data-tv-macro-desc', '1');
      var links = descBox.querySelectorAll('a[href]');
      for (var j = 0; j < links.length; j++) links[j].setAttribute('tabindex', '-1');
    }
    // Обложка (.b-sidecover) из навигации исключена: в левой колонке
    // выделяется только кнопка трейлера.
    var covers = document.querySelectorAll('.b-post__infotable_left .b-sidecover');
    for (var c = 0; c < covers.length; c++) {
      covers[c].setAttribute('tabindex', '-1');
      var coverLinks = covers[c].querySelectorAll('a[href]');
      for (var k = 0; k < coverLinks.length; k++) {
        coverLinks[k].setAttribute('tabindex', '-1');
      }
    }
  }

  function enhancePlayer() {
    enhanceTitleControls();
    var player = playerElement();
    if (!player) return;
    if (!player.hasAttribute('tabindex')) player.setAttribute('tabindex', '0');
    player.setAttribute('data-tv-player', '1');
    updateCenterPlay();
  }

  function clickPlayerControl(el) {
    var rect = el.getBoundingClientRect();
    var options = {
      bubbles: true,
      cancelable: true,
      view: window,
      clientX: rect.left + rect.width / 2,
      clientY: rect.top + rect.height / 2
    };
    var events = ['mousedown', 'mouseup', 'click'];
    for (var i = 0; i < events.length; i++) {
      try { el.dispatchEvent(new MouseEvent(events[i], options)); } catch (e) { /* ignore */ }
    }
  }

  function activate() {
    markDpad();
    var el = document.activeElement;
    if (!el || el === document.body || el === document.documentElement) return 'none';

    if (isPlayerFocused(el)) {
      // OK на плеере — пауза/воспроизведение (на пульте Mi Box отдельной
      // кнопки play/pause нет). Во время буферизации на старте не дёргаем.
      var video = findVideo();
      if (video && !video.paused && !video.ended) {
        pausePlayer();
      } else {
        playPlayer();
      }
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-macro-desc')) {
      // OK на блоке описания целиком — заход внутрь по ссылкам, если ссылок
      // нет (чистый синопсис) — сразу к плееру.
      var firstLink = descLinks(el)[0];
      if (firstLink) {
        focusElement(firstLink);
      } else {
        focusMacroZone('player');
      }
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-seek')) {
      postHostMessage({ type: 'seekDialog' });
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-cc')) {
      // Меню субтитров PlayerJS на маленьких экранах обрезается —
      // открываем нативный диалог выбора дорожки.
      postHostMessage({ type: 'prepareSubtitles' });
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-volume')) {
      toggleMute();
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-gear')) {
      // Шестерёнка PlayerJS открывает нативное меню плеера: в нём перевод,
      // качество, громкость и перемотка выбираются пультом надёжно.
      postHostMessage({ type: 'playerMenu' });
      return 'clicked';
    }

    if (el.getAttribute && el.getAttribute('data-tv-fullscreen')) {
      // Полный экран требует пользовательского жеста — Kotlin отправит
      // нативную клавишу F, которую понимает PlayerJS.
      return 'fullscreen';
    }

    if (el.getAttribute && el.getAttribute('data-tv-control')) {
      var previous = el.getBoundingClientRect();
      clickPlayerControl(el);
      // После клика по строке меню фокус может потеряться — возвращаем его
      // на текущее качество/ближайший пункт подменю.
      window.setTimeout(function () { refocusAfterMenu(previous); }, 300);
      return 'clicked';
    }

    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'input' || tag === 'textarea') {
      // Фокус на поле: Kotlin-сторона покажет экранную клавиатуру.
      return 'editable';
    }
    if (typeof el.click === 'function') {
      // Пункты-переключатели вида <a> превращаем в span, иначе обработчик
      // сайта их игнорирует, а переход на rezka-tv.org блокируется.
      clickSwitcherItem(el);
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
      + 'html body.tv-dpad [data-tv-player]:focus{outline:3px solid #ff7a1a!important;outline-offset:2px!important;}'
      // Блок описания выделяется целиком одной рамкой.
      + 'html body.tv-dpad [data-tv-macro-desc]:focus{outline:3px solid #ff7a1a!important;outline-offset:4px!important;background:rgba(255,122,26,0.08)!important;}'
      // Время PlayerJS накладывается само на себя — показываем своё.
      + 'html body #player [data-tv-time]{display:none!important;}'
      + 'html body #player [data-tv-center-play]{display:none!important;}'
      // Расширенные зоны касания кнопок панели (визуальный размер не меняем):
      // псевдо-элемент расширяет хит-область вверх/вниз, соседи по горизонтали не страдают.
      // Шкале — только вертикальное расширение через ::after: менять её высоту
      // нельзя, PlayerJS позиционирует заливку и ползунок от исходных 11px.
      + 'html body #player [data-tv-gear]::after,html body #player [data-tv-fullscreen]::after,'
      + 'html body #player [data-tv-volume]::after,html body #player [data-tv-cc]::after,'
      + 'html body #player [data-tv-playbtn]::after{content:"";position:absolute;left:-3px;right:-3px;top:-8px;bottom:-8px;}'
      + 'html body #player [data-tv-seek]::after{content:"";position:absolute;left:0;right:0;top:-7px;bottom:-7px;}'
      // Точка позиции PlayerJS (20×20) ставится левым краем на конец линии;
      // сдвигаем на половину ширины, чтобы совпадал центр точки и конец линии.
      + 'html body #player [data-tv-timeline-dot]{margin-left:-10px!important;}'
      // Шестерёнка и fullscreen у PlayerJS стоят на 31px при ширине 35px —
      // слегка раздвигаем, чтобы rect не перекрывались.
      + 'html body #player [data-tv-gear]{margin-left:-2px!important;}'
      + 'html body #player [data-tv-fullscreen]{margin-left:3px!important;}'
      // Карточки видео (карусель и списки): вместо рамки вокруг текста —
      // оранжевые полосы сверху и снизу постера.
      + 'html body.tv-dpad .b-content__inline_item{position:relative!important;}'
      + 'html body.tv-dpad .b-content__inline_item-cover{position:relative!important;}'
      + 'html body.tv-dpad .b-content__inline_item:focus,'
      + 'html body.tv-dpad .b-content__inline_item :focus{outline:none!important;}'
      + 'html body.tv-dpad .b-content__inline_item:focus-within .b-content__inline_item-cover::before,'
      + 'html body.tv-dpad .b-content__inline_item:focus-within .b-content__inline_item-cover::after{content:"";position:absolute;left:0;right:0;height:4px;background:#ff7a1a;border-radius:2px;pointer-events:none;}'
      + 'html body.tv-dpad .b-content__inline_item:focus-within .b-content__inline_item-cover::before{top:0;}'
      + 'html body.tv-dpad .b-content__inline_item:focus-within .b-content__inline_item-cover::after{bottom:0;}'
      // В режиме курсора живой поиск сайта не должен исчезать после blur
      // поля ввода: держим список и полную ширину формы, пока есть
      // результаты (классы ставит setupSearchKeep/updateSearchKeep).
      + 'html.tv-cursor #search-results.tv-search-keep{display:block!important;}'
      + 'html.tv-cursor #search.tv-search-form-keep{width:100%!important;}'
      + 'html.tv-cursor #search.tv-search-form-keep .b-search__submit{opacity:1!important;}'
      // Бездействие в fullscreen: скрываем все оверлеи плеера, оставляя видео/iframe.
      + 'html.tv-fs-idle .tv-fs-root > *:not(.tv-fs-keep){display:none!important;}';
    (document.head || document.documentElement).appendChild(style);
  }

  // Тач-цели: фильтры и второстепенные ссылки увеличиваются до удобного
  // для пальца размера. Включается только после первого касания.
  function touchScale() {
    var scale = window.visualViewport ? visualViewport.scale : 1;
    if (!scale || scale >= 0.9) return 1;
    return Math.min(1.6, 1 / scale);
  }

  function ensureTouchStyle() {
    if (document.getElementById('__tv_touch_style')) return;
    var style = document.createElement('style');
    style.id = '__tv_touch_style';
    var k = touchScale();
    var padV = Math.round(18 * k);
    var padH = Math.round(12 * k);
    var submit = Math.round(48 * k);
    var loginPad = Math.round(8 * k);
    var control = Math.round(64 * k);
    style.textContent =
      'body.tv-touch .b-content__main_filters a{padding:' + padV + 'px ' + padH + 'px!important;display:inline-block!important;}'
      + 'body.tv-touch .b-content__main_filters{height:auto!important;line-height:1.3!important;}'
      + 'body.tv-touch .b-tophead__login,body.tv-touch .b-tophead__register_page{padding:' + loginPad + 'px 6px!important;}'
      + 'body.tv-touch .b-search__submit{min-width:' + submit + 'px!important;height:' + submit + 'px!important;}'
      + 'body.tv-touch .b-newest_slider .cntrl{width:' + control + 'px!important;}'
      // Переводы, серии и ссылки описания — выше и удобнее для пальца.
      + 'body.tv-touch .b-translator__item{min-height:44px!important;}'
      + 'body.tv-touch #topnav-menu a{padding-top:' + padV + 'px!important;padding-bottom:' + padV + 'px!important;}'
      + 'body.tv-touch .b-simple_episode__item{min-height:44px!important;}'
      + 'body.tv-touch .b-post__info a{display:inline-block!important;padding:9px 6px!important;}'
      + 'body.tv-touch .b-post__info{font-size:13px!important;line-height:1.5!important;}'
      + 'body.tv-touch .b-content__inline_item .misc{font-size:12.5px!important;line-height:1.4!important;}';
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

  function subtitleColors(mode) {
    var m = String(mode || 'site').toLowerCase();
    if (m === 'dark') return { bg: 'rgba(0, 0, 0, 0.9)', fg: '#ffffff', shadow: 'none' };
    if (m === 'light') return { bg: 'rgba(255, 255, 255, 0.92)', fg: '#111111', shadow: 'none' };
    if (m === 'none') return { bg: 'transparent', fg: '#ffffff', shadow: '0 0 4px rgba(0, 0, 0, 0.95)' };
    return { bg: 'rgba(0, 0, 0, 0.7)', fg: '#ffffff', shadow: 'none' };
  }

  function subtitleLayerBasePx() {
    var layer = document.getElementById('pjs_cdnplayer_subtitle');
    if (layer) {
      var inline = String(layer.style.fontSize || '').trim();
      var m = inline.match(/^([0-9.]+)px$/i);
      if (m) {
        var v = parseFloat(m[1]);
        if (v > 0) return v;
      }
    }
    return 14;
  }

  function ensureCueStyle() {
    var style = document.getElementById('__tv_cue_style');
    if (!style) {
      style = document.createElement('style');
      style.id = '__tv_cue_style';
      (document.head || document.documentElement).appendChild(style);
    }
    var scale = (typeof cueScale === 'number' && cueScale > 0) ? cueScale : 100;
    var base = subtitleLayerBasePx();
    var layerPx = Math.round(base * scale) / 100;
    var colors = subtitleColors(subtitleBackground);
    var key = [scale, subtitleBackground, base, colors.bg, colors.fg, colors.shadow].join('|');
    if (key === subtitleStyleKey && style.textContent) return;
    subtitleStyleKey = key;
    style.textContent =
      'video::cue{font-size:' + scale + '%!important;background-color:' + colors.bg +
        '!important;color:' + colors.fg + '!important;text-shadow:' + colors.shadow + '!important;}' +
      '#pjs_cdnplayer_subtitle{font-size:' + layerPx + 'px!important;}' +
      '#pjs_cdnplayer_subtitle span,#pjs_cdnplayer_subtitle font,#pjs_cdnplayer_subtitle div{' +
        'font-size:inherit!important;background-color:' + colors.bg +
        '!important;color:' + colors.fg + '!important;text-shadow:' + colors.shadow + '!important;}' +
      '#pjs_cdnplayer_subtitle[data-tv-sub-off="1"]{display:none!important;}';
  }

  /* ---------- Плотность каталога (FR-16) ---------- */

  function isCatalogDensityPage() {
    var path = location.pathname || '/';
    if (path === '/') return true;
    if (/^\/(films|series|cartoons|animation|documentaries)\/(?:.*\/)?\d+-[^/]+\.html$/.test(path)) return false;
    return /^\/(films|series|cartoons|animation|documentaries)(\/.*)?$/.test(path);
  }

  function densityContainer() {
    return document.querySelector('.b-content__inline_items');
  }

  function densityCards() {
    return document.querySelectorAll('.b-content__inline_items > .b-content__inline_item');
  }

  var densityState = {
    requested: 0,
    effective: 0,
    diagKey: '',
    observer: null,
    timer: 0
  };

  function postDensityDiagnostic(reason) {
    var key = (location.pathname || '/') + '|' + reason;
    if (densityState.diagKey === key) return;
    densityState.diagKey = key;
    postHostMessage({
      type: 'diagnostic',
      kind: 'density',
      reason: reason,
      path: location.pathname || '/'
    });
  }

  function densityCss(columns) {
    return 'html.tv-density-on .b-content__inline_items{display:grid!important;'
      + 'grid-template-columns:repeat(' + columns + ',minmax(0,1fr))!important;'
      + 'gap:18px 14px!important;width:calc(100vw - 40px)!important;'
      + 'max-width:calc(100vw - 40px)!important;margin-left:auto!important;margin-right:auto!important;'
      + 'box-sizing:border-box!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item{display:block!important;'
      + 'float:none!important;width:auto!important;min-width:0!important;max-width:none!important;'
      + 'margin:0!important;padding:0!important;box-sizing:border-box!important;height:auto!important;min-height:0!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-cover{width:100%!important;max-width:100%!important;height:auto!important;position:relative!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-cover > a{display:block!important;width:100%!important;height:auto!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-cover img{width:100%!important;max-width:100%!important;height:auto!important;display:block!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-link{width:100%!important;max-width:100%!important;'
      + 'overflow-wrap:anywhere!important;word-break:break-word!important;box-sizing:border-box!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-link a{white-space:normal!important;'
      + 'overflow-wrap:anywhere!important;word-break:break-word!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-content__inline_item-link div{white-space:normal!important;'
      + 'line-height:1.25!important;font-size:12px!important;overflow-wrap:anywhere!important;}'
      + 'html.tv-density-on .b-content__inline_items > .b-navigation{grid-column:1 / -1!important;width:100%!important;margin-top:6px!important;}';
  }

  function densityAnchorElement() {
    var active = document.activeElement;
    if (active && active.closest) {
      var activeCard = active.closest('.b-content__inline_items > .b-content__inline_item');
      if (activeCard) return activeCard;
    }
    var cards = densityCards();
    for (var i = 0; i < cards.length; i++) {
      var r = cards[i].getBoundingClientRect();
      if (r.bottom > 0 && r.top < window.innerHeight) return cards[i];
    }
    return cards.length ? cards[0] : null;
  }

  function captureDensityAnchor() {
    var el = densityAnchorElement();
    if (!el) return null;
    var rect = el.getBoundingClientRect();
    return {
      el: el,
      offsetTop: rect.top,
      active: document.activeElement,
      scrollY: window.scrollY || 0
    };
  }

  function restoreDensityAnchor(anchor) {
    if (!anchor || !anchor.el) return;
    if (!anchor.el.isConnected) {
      if (anchor.scrollY) {
        try { window.scrollTo(0, anchor.scrollY); } catch (e) { /* ignore */ }
      }
      return;
    }
    var apply = function () {
      if (!anchor.el.isConnected) return;
      var rect = anchor.el.getBoundingClientRect();
      var delta = rect.top - anchor.offsetTop;
      if (Math.abs(delta) > 1) {
        try { window.scrollBy(0, delta); } catch (e) { /* ignore */ }
      }
      if (anchor.active && anchor.active.isConnected && !CONFIG.cursorControl &&
          document.activeElement !== anchor.active && typeof anchor.active.focus === 'function') {
        try { anchor.active.focus({ preventScroll: true }); }
        catch (e) { try { anchor.active.focus(); } catch (e2) { /* ignore */ } }
      }
    };
    apply();
    if (window.requestAnimationFrame) window.requestAnimationFrame(apply);
    window.setTimeout(apply, 80);
  }

  function ensureDensityObserver(enabled) {
    if (enabled && !densityState.observer && document.body) {
      try {
        densityState.observer = new MutationObserver(function () {
          if (densityState.timer) window.clearTimeout(densityState.timer);
          densityState.timer = window.setTimeout(validateDensity, 180);
        });
        densityState.observer.observe(document.body, { childList: true, subtree: true });
      } catch (e) {
        densityState.observer = null;
      }
    } else if (!enabled && densityState.observer) {
      try { densityState.observer.disconnect(); } catch (e) { /* ignore */ }
      densityState.observer = null;
      if (densityState.timer) {
        window.clearTimeout(densityState.timer);
        densityState.timer = 0;
      }
    }
  }

  function removeDensity() {
    var style = document.getElementById('__tv_density_style');
    if (style && style.parentNode) style.parentNode.removeChild(style);
    document.documentElement.classList.remove('tv-density-on');
    ensureDensityObserver(false);
  }

  function validateDensity() {
    if (densityState.requested <= 0) return;
    if (!isCatalogDensityPage()) {
      removeDensity();
      return;
    }
    var container = densityContainer();
    var cards = densityCards();
    if (!container || !cards.length) {
      removeDensity();
      postDensityDiagnostic('selector_miss');
      return;
    }
    var currentStyle = document.getElementById('__tv_density_style');
    if (!document.documentElement.classList.contains('tv-density-on') ||
        !currentStyle || currentStyle.getAttribute('data-cols') !== String(densityState.effective)) {
      var style = currentStyle;
      if (!style) {
        style = document.createElement('style');
        style.id = '__tv_density_style';
        (document.head || document.documentElement).appendChild(style);
      }
      var cols = densityState.effective >= 3 && densityState.effective <= 7
        ? densityState.effective : 3;
      style.setAttribute('data-cols', String(cols));
      style.textContent = densityCss(cols);
      document.documentElement.classList.add('tv-density-on');
    }
    ensureDensityObserver(true);
  }

  function applyCatalogDensity(requestedColumns, effectiveColumns) {
    var requested = Math.round(Number(requestedColumns) || 0);
    requested = (requested === 3 || requested === 4 || requested === 5 ||
      requested === 6 || requested === 7) ? requested : 0;
    var effective = Math.round(Number(effectiveColumns) || 0);
    if (requested === 0 || effective < 3 || effective > 7) effective = requested === 0 ? 0 : requested;
    densityState.requested = requested;
    densityState.effective = effective;
    if (requested === 0) {
      removeDensity();
      return false;
    }
    if (!isCatalogDensityPage()) {
      removeDensity();
      return false;
    }
    var container = densityContainer();
    var cards = densityCards();
    if (!container || !cards.length) {
      removeDensity();
      postDensityDiagnostic('selector_miss');
      return false;
    }
    var existing = document.getElementById('__tv_density_style');
    if (existing && existing.getAttribute('data-cols') === String(effective) &&
        document.documentElement.classList.contains('tv-density-on')) {
      ensureDensityObserver(true);
      return true;
    }
    var anchor = captureDensityAnchor();
    var style = existing;
    if (!style) {
      style = document.createElement('style');
      style.id = '__tv_density_style';
      (document.head || document.documentElement).appendChild(style);
    }
    style.setAttribute('data-cols', String(effective));
    style.textContent = densityCss(effective);
    document.documentElement.classList.add('tv-density-on');
    densityState.diagKey = '';
    ensureDensityObserver(true);
    restoreDensityAnchor(anchor);
    return true;
  }

  function applySettings(next) {
    if (!next) return;
    if (typeof next.subtitleScale === 'number' && next.subtitleScale > 0) {
      cueScale = next.subtitleScale;
    }
    if (typeof next.subtitleBackground === 'string' && next.subtitleBackground) {
      subtitleBackground = next.subtitleBackground;
    }
    if (typeof next.seekStep === 'number' && next.seekStep > 0) {
      CONFIG.seekStep = next.seekStep;
    }
    if (typeof next.titleFocus === 'string' && next.titleFocus) {
      TITLE = next.titleFocus;
    }
    if (typeof next.cursorControl === 'boolean') {
      CONFIG.cursorControl = next.cursorControl;
    }
    syncCursorClass();
    updateSearchKeep();
    ensureCueStyle();
    if (typeof next.catalogColumns === 'number') {
      var eff = typeof next.catalogColumnsEffective === 'number'
        ? next.catalogColumnsEffective : next.catalogColumns;
      applyCatalogDensity(next.catalogColumns, eff);
    }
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
      // В режиме курсора фокус страниц не нужен — только позиция прокрутки.
      var el = CONFIG.cursorControl ? null : findElement(state.el);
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
    // В режиме курсора рамка фокуса на плеере только путает: D-pad управляет
    // курсором, а не фокусом элементов.
    if (CONFIG.cursorControl) return;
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
    // В режиме курсора клики приходят синтетическими touch-событиями из
    // Kotlin (клик курсора). Их нельзя принимать за касание пальцем и
    // переключать страницу в tv-touch: иначе меняются высоты тач-целей и
    // вёрстка прыгает под курсором (плеер уезжает вниз на первом клике).
    if (CONFIG.cursorControl) return;
    try { localStorage.setItem('tv:touch', '1'); } catch (e) { /* ignore */ }
    document.body.classList.remove('tv-dpad');
    document.body.classList.add('tv-touch');
    ensureTouchStyle();
  }, true);

  document.addEventListener('play', postPlaybackState, true);
  document.addEventListener('pause', postPlaybackState, true);
  document.addEventListener('ended', postPlaybackState, true);
  document.addEventListener('play', updateCenterPlay, true);
  document.addEventListener('pause', updateCenterPlay, true);
  document.addEventListener('ended', updateCenterPlay, true);

  document.addEventListener('timeupdate', function (event) {
    var target = event && event.target;
    if (target && String(target.tagName || '').toLowerCase() === 'video' &&
        TITLE_PAGE.test(location.pathname) && !isMainVideoTarget(target)) {
      return;
    }
    sendProgress(false);
    updateTimeBadge();
  }, true);
  document.addEventListener('durationchange', updateTimeBadge, true);
  document.addEventListener('loadedmetadata', updateTimeBadge, true);
  document.addEventListener('loadedmetadata', function () {
    window.setTimeout(tryPendingSeek, 300);
  }, true);
  document.addEventListener('canplay', function () {
    window.setTimeout(tryPendingSeek, 300);
  }, true);
  document.addEventListener('pause', function (event) {
    var target = event && event.target;
    if (target && String(target.tagName || '').toLowerCase() === 'video' &&
        TITLE_PAGE.test(location.pathname) && !isMainVideoTarget(target)) {
      return;
    }
    sendProgress(true);
  }, true);
  document.addEventListener('ended', function (event) {
    var target = event && event.target;
    if (target && String(target.tagName || '').toLowerCase() === 'video' &&
        TITLE_PAGE.test(location.pathname) && !isMainVideoTarget(target)) {
      return;
    }
    sendProgress(true);
  }, true);
  window.addEventListener('pagehide', function () { sendProgress(true); }, true);
  window.addEventListener('beforeunload', function () { sendProgress(true); });

  document.addEventListener('fullscreenchange', function () {
    subtitleStyleKey = '';
    ensureCueStyle();
    window.setTimeout(ensureCueStyle, 250);
    postHostMessage({
      type: 'fullscreenState',
      fullscreen: !!document.fullscreenElement
    });
  });

  /* ---------- Тач-жесты на видео ---------- */

  var videoTapStart = null;
  var videoTapTimer = 0;
  var videoLastTapAt = 0;
  var videoLastTapX = 0;
  var videoLastTapY = 0;

  function isVideoTouchArea(x, y) {
    var player = activePlayerRoot();
    if (!player) return false;
    var rect = player.getBoundingClientRect();
    if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return false;
    // Нижняя полоса — панель управления, её не перехватываем.
    return y <= rect.top + rect.height * 0.78;
  }

  // Текст внутри плеера — это меню/подписи PlayerJS, а не поверхность видео.
  function isPlayerMenuTarget(target, player) {
    var el = target;
    while (el && el !== player) {
      var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (text && text.length <= 40) {
        var rect = el.getBoundingClientRect();
        if (rect.width >= 20 && rect.height >= 10 &&
            rect.width <= 320 && rect.height <= 140) {
          return true;
        }
      }
      el = el.parentElement;
    }
    return false;
  }

  function onVideoTouchStart(event) {
    videoTapStart = null;
    var player = activePlayerRoot();
    if (!player || !event.touches || event.touches.length !== 1) return;
    var touch = event.touches[0];
    var now = Date.now();
    var secondTap = videoLastTapAt > 0 && now - videoLastTapAt <= 420 &&
      Math.abs(touch.clientX - videoLastTapX) <= 24 &&
      Math.abs(touch.clientY - videoLastTapY) <= 24;
    if (!secondTap) {
      var target = event.target;
      if (target && isPlayerMenuTarget(target, player)) return;
      if (!isVideoTouchArea(touch.clientX, touch.clientY)) return;
    }
    videoTapStart = { x: touch.clientX, y: touch.clientY, time: now };
  }

  function onVideoTouchEnd(event) {
    if (!videoTapStart || !event.changedTouches || event.changedTouches.length !== 1) {
      videoTapStart = null;
      return;
    }
    var touch = event.changedTouches[0];
    var moved = Math.abs(touch.clientX - videoTapStart.x) + Math.abs(touch.clientY - videoTapStart.y);
    var duration = Date.now() - videoTapStart.time;
    videoTapStart = null;
    if (moved > 18 || duration > 400) return;

    if (event.cancelable) event.preventDefault();
    event.stopPropagation();
    handleVideoTap(touch.clientX, touch.clientY);
  }

  function handleVideoTap(x, y) {
    var now = Date.now();
    if (now - videoLastTapAt < 420) {
      videoLastTapAt = 0;
      videoLastTapX = 0;
      videoLastTapY = 0;
      if (videoTapTimer) {
        window.clearTimeout(videoTapTimer);
        videoTapTimer = 0;
      }
      requestFullscreenToggle();
      return;
    }
    videoLastTapAt = now;
    videoLastTapX = Number(x) || 0;
    videoLastTapY = Number(y) || 0;
    if (videoTapTimer) window.clearTimeout(videoTapTimer);
    videoTapTimer = window.setTimeout(function () {
      videoTapTimer = 0;
      videoLastTapAt = 0;
      videoLastTapX = 0;
      videoLastTapY = 0;
      media('toggle');
      wakePlayerControls();
    }, 280);
  }

  function requestFullscreenToggle() {
    // Выход из DOM-fullscreen не требует жеста.
    try {
      if (document.fullscreenElement && document.exitFullscreen) {
        document.exitFullscreen();
        return;
      }
    } catch (e) {
      /* попробуем через кнопку/хост ниже */
    }
    // Вход: внутри обработчика касания сохраняется пользовательский жест.
    // Сначала раскрываем/размечаем панель PlayerJS (если она была скрыта),
    // затем кликаем штатную кнопку полноэкранного режима.
    wakePlayerControls();
    enhancePlayerControls();
    var btn = document.querySelector('[data-tv-fullscreen]');
    if (btn && typeof btn.click === 'function') {
      try {
        btn.click();
        return;
      } catch (e) {
        /* fallback ниже */
      }
    }
    // Если кнопка ещё не размечена — запрашиваем fullscreen у контейнера
    // плеера напрямую.
    var root = document.querySelector('#oframecdnplayer') || activePlayerRoot();
    try {
      if (root && root.requestFullscreen) {
        root.requestFullscreen();
        return;
      }
    } catch (e) {
      /* fallback ниже */
    }
    var video = document.querySelector('video');
    try {
      if (video && typeof video.webkitEnterFullscreen === 'function') {
        video.webkitEnterFullscreen();
        return;
      }
    } catch (e) {
      /* fallback ниже */
    }
    postHostMessage({ type: 'fullscreen' });
  }

  // Касание в плеере: сразу размечаем кнопки (шестерёнку нужно поймать
  // до click и до жеста паузы), затем ещё раз — для появившегося меню.
  document.addEventListener('touchstart', function (event) {
    var player = activePlayerRoot();
    if (!player || !player.contains(event.target)) return;
    enhancePlayerControls();
    updateCenterPlay();
    window.setTimeout(function () {
      enhancePlayerControls();
      updateCenterPlay();
    }, 180);
  }, true);

  document.addEventListener('touchstart', onVideoTouchStart, true);
  document.addEventListener('touchend', onVideoTouchEnd, true);

  // Тап по шестерёнке на тач-экране тоже открывает нативное меню:
  // выпадающее меню PlayerJS на 800×454 обрезается и не нажимается.
  var lastTouchAt = 0;
  document.addEventListener('touchstart', function () {
    lastTouchAt = Date.now();
  }, true);
  // Тап/клик по пункту-переключателю, отрисованному как <a> (см. asAjaxItem):
  // перехватываем до навигации, превращаем в span и кликаем уже его —
  // срабатывает штатный AJAX-обработчик сайта на текущем зеркале.
  document.addEventListener('click', function (event) {
    var item = switcherItemFrom(event.target);
    if (!item || (item.tagName || '').toLowerCase() !== 'a') return;
    if (event.cancelable) event.preventDefault();
    event.stopPropagation();
    if (event.stopImmediatePropagation) event.stopImmediatePropagation();
    clickSwitcherItem(item);
  }, true);

  document.addEventListener('click', function (event) {
    if (window.__tvGearClickSkip) return;
    var target = event.target;
    if (!target || !target.closest) return;
    var menuType = null;
    if (target.closest('[data-tv-cc]') || target.closest('[data-tv-cc-hit]')) {
      menuType = 'prepareSubtitles';
    } else if (target.closest('[data-tv-gear]') || target.closest('[data-tv-gear-hit]')) {
      menuType = 'playerMenu';
    }
    if (!menuType) return;
    event.preventDefault();
    event.stopPropagation();
    postHostMessage({ type: menuType });
  }, true);

  // Свайп по карусели новинок: штатная навигация сайта работает
  // от мыши/стрелок, касанием ленту двигаем сами.
  var sliderTouchStart = null;
  document.addEventListener('touchstart', function (event) {
    sliderTouchStart = null;
    if (!event.touches || event.touches.length !== 1) return;
    var target = event.target;
    var slider = target && target.closest ? target.closest('.b-newest_slider') : null;
    if (!slider) return;
    sliderTouchStart = {
      x: event.touches[0].clientX,
      y: event.touches[0].clientY,
      slider: slider
    };
  }, true);
  document.addEventListener('touchend', function (event) {
    var start = sliderTouchStart;
    sliderTouchStart = null;
    if (!start || !event.changedTouches || event.changedTouches.length !== 1) return;
    var touch = event.changedTouches[0];
    var dx = touch.clientX - start.x;
    var dy = touch.clientY - start.y;
    if (Math.abs(dx) <= 60 || Math.abs(dx) <= Math.abs(dy) * 1.5) return;
    var arrow = start.slider.querySelector(dx < 0 ? '.cntrl.next' : '.cntrl.prev');
    if (!arrow) return;
    if (event.cancelable) event.preventDefault();
    try { arrow.click(); } catch (e) { /* ignore */ }
  }, { capture: true, passive: false });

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

  function focusContent() {
    var last = window.__tvLastFocus;
    if (last && last.isConnected && isVisible(last)) {
      focusElement(last);
      return true;
    }
    var cards = document.querySelectorAll('.b-content__inline_item a[href]');
    for (var i = 0; i < cards.length; i++) {
      if (isVisible(cards[i])) {
        focusElement(cards[i]);
        return true;
      }
    }
    var first = pick('down');
    if (first) {
      focusElement(first);
      return true;
    }
    return false;
  }

  // Сообщаем Kotlin, когда фокус в поле ввода: тогда D-pad/OK уходят
  // в экранную клавиатуру, а не в JS-навигацию.
  function isEditableElement(el) {
    if (!el) return false;
    var tag = (el.tagName || '').toLowerCase();
    return tag === 'input' || tag === 'textarea' || tag === 'select' || !!el.isContentEditable;
  }

  function postEditableFocus() {
    postHostMessage({ type: 'editable', value: isEditableElement(document.activeElement) });
  }

  document.addEventListener('focusin', postEditableFocus, true);
  document.addEventListener('focusout', function () {
    window.setTimeout(postEditableFocus, 80);
  }, true);
  postEditableFocus();

  /* ---------- Проверка проверочной страницы и пустой выдачи (FR-17) ---------- */

  function classifyPage() {
    try {
      var title = document.title || '';
      var bodyText = document.body ? (document.body.innerText || '').slice(0, 12000) : '';
      var re = /проверяем, что вы не бот|проверка браузера|проверочная страница|checking your browser|just a moment|ddos-guard|verify you are human|attention required|доступ ограничен/i;
      var challengeNodes = false;
      try {
        challengeNodes = !!document.querySelector(
          '#anubis_challenge,#anubis_version,script[src*="challenge-platform"],.cf-challenge-running,.cf-browser-verification'
        );
      } catch (e) { challengeNodes = false; }
      var htmlHead = document.documentElement
        ? String(document.documentElement.innerHTML || '').slice(0, 65536) : '';
      var htmlChallenge = /anubis_challenge|anubis_version|cf-challenge|challenge-platform/i.test(htmlHead);
      if (re.test(title) || re.test(bodyText) || challengeNodes || htmlChallenge) {
        return 'challenge_pending';
      }
      var path = location.pathname || '/';
      var isSearch = /^\/search(?:\/|$)/.test(path);
      var isTitle = /^\/(films|series|cartoons|animation|documentaries)\/(?:.*\/)?\d+-[^/]+\.html$/.test(path);
      var isCatalog = !isTitle && /^\/(films|series|cartoons|animation|documentaries)(\/.*)?$/.test(path);
      if (!isSearch && !isCatalog) return 'ok';
      var cards = document.querySelectorAll('.b-content__inline_item').length;
      var contentBox = document.querySelector('.b-content');
      var content = ((contentBox ? contentBox.innerText : '') || bodyText || '').toLowerCase();
      var emptyMarker = content.indexOf('не удалось ничего найти') >= 0 ||
        content.indexOf('ничего не можем найти') >= 0 ||
        content.indexOf('ничего не найдено') >= 0;
      if (isSearch) {
        if (cards > 0) return 'search_results';
        if (emptyMarker) return 'search_empty';
        return 'search_loading';
      }
      if (cards > 0) return 'catalog_results';
      if (emptyMarker) return 'catalog_empty';
      return 'catalog_loading';
    } catch (e) {
      return 'ok';
    }
  }

  window.__tvNav = nav;
  window.__tvActivate = activate;
  window.__tvMedia = media;
  window.__tvApplySettings = applySettings;
  window.__tvFocusSearch = focusSearch;
  window.__tvFocusContent = focusContent;
  window.__tvResume = tvResume;
  window.__tvSendProgress = sendProgress;
  window.__tvPlayerInfo = playerInfo;
  window.__tvSetTranslator = setTranslator;
  window.__tvSetTranslatorById = setTranslatorById;
  window.__tvSetQualityByIndex = setQualityByIndex;
  window.__tvSetSubtitleChoice = setSubtitleChoice;
  window.__tvCollectSubtitles = collectSubtitleTracksAsync;
  window.__tvCancelPlayerActions = cancelPlayerActions;
  window.__tvTakeDialogPlayback = takeDialogPlayback;
  window.__tvCursorHover = cursorHover;
  window.__tvSetFullscreenUiHidden = setFullscreenUiHidden;
  window.__tvFullscreenWake = fullscreenWake;
  window.__tvSetVolume = setVolume;
  window.__tvSetQuality = setQuality;
  window.__tvSeekTo = seekTo;
  window.__tvSearch = tvSearch;
  window.__tvSetSubtitle = setSubtitle;
  window.__tvPrepareSubtitles = prepareSubtitles;
  window.__tvPauseForDialog = pauseForDialog;
  window.__tvResumeAfterDialog = resumeAfterDialog;
  window.__tvSendCardMeta = sendCardMeta;
  window.__tvCancelResume = cancelResumeInternal;
  window.__tvStartOver = startOver;
  window.__tvClassifyPage = classifyPage;
  window.__tvRestoreSearchHints = restoreSearchHints;
  window.__tvRestoreSearchState = restoreSearchState;
  window.__tvApplyCatalogDensity = applyCatalogDensity;
  window.__tvSleepStop = sleepStop;
  window.__tvClearSleepStop = clearSleepStop;
  window.__tvRequestEpisodeTransition = requestEpisodeTransition;
  window.__tvCancelSiteNext = cancelSiteNextOverlay;
  window.__tvPlaybackSnapshot = function () {
    return {
      url: location.href,
      current: currentEpisodeInfo(),
      nextEpisode: nextEpisodeInfo(),
      prevEpisode: prevEpisodeInfo(),
      mainVideo: !!mainVideoElement(),
      sleepStopPending: sleepStopPending,
      transitionActive: episodeTransition.active
    };
  };

  ensureFocusStyle();
  ensureTouchStyle();
  restoreInputMode();
  ensureCueStyle();
  window.setInterval(function () {
    var layer = document.getElementById('pjs_cdnplayer_subtitle');
    if (layer) ensureCueStyle();
  }, 900);
  if (typeof CONFIG.catalogColumns === 'number' && CONFIG.catalogColumns > 0) {
    var initDensity = typeof CONFIG.catalogColumnsEffective === 'number'
      ? CONFIG.catalogColumnsEffective : CONFIG.catalogColumns;
    applyCatalogDensity(CONFIG.catalogColumns, initDensity);
  }
  setupSearchKeep();
  enhancePlayer();
  normalizeLayout();
  window.setTimeout(normalizeLayout, 600);
  window.setTimeout(normalizeLayout, 1800);
  if (!restoreState()) {
    focusTitlePlayer();
  }

  blockSiteAutoNext();
  window.setInterval(postPlaybackState, 2000);
  window.setTimeout(postPlaybackState, 1200);
  window.setInterval(keepControlsAwake, 1200);
  scheduleCardMeta();
})();
