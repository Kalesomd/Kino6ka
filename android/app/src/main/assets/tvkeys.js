(function () {
  if (window.__tvKeysInstalled) return;
  window.__tvKeysInstalled = true;

  var CONFIG = window.__tvSettings || {};
  var FOCUSABLE = 'a[href],button,input,select,textarea,[tabindex]';
  var STATE_PREFIX = 'tv:state:v1:';
  var STATE_TTL_MS = 6 * 60 * 60 * 1000;
  var TITLE = CONFIG.titleFocus || '#player';
  var TITLE_PAGE = /^\/(films|series|cartoons|animation|documentaries)\/.*\/\d+-[^/]+\.html$/;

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
    try { text = JSON.stringify(payload); } catch (e) { return; }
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
    return seekTo(target);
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
    var stale = player.querySelectorAll('[data-tv-cc]');
    for (var s = 0; s < stale.length; s++) stale[s].removeAttribute('data-tv-cc');
    var icons = player.querySelectorAll('[class*="cc_icon"]');
    for (var i = 0; i < icons.length; i++) {
      var ir = icons[i].getBoundingClientRect();
      if (ir.width < 3 || ir.height < 3) continue;
      var ix = ir.left + ir.width / 2;
      var iy = ir.top + ir.height / 2;
      if (iy < playerRect.top + playerRect.height * 0.6) continue;
      var ctrls = player.querySelectorAll('[data-tv-control]');
      for (var j = 0; j < ctrls.length; j++) {
        var el = ctrls[j];
        if (el.getAttribute('data-tv-gear') || el.getAttribute('data-tv-fullscreen') ||
            el.getAttribute('data-tv-seek')) continue;
        var r = el.getBoundingClientRect();
        if (ix >= r.left && ix <= r.right && iy >= r.top && iy <= r.bottom) {
          el.setAttribute('data-tv-cc', '1');
          markTouchOverlay(el, 'cc');
          return;
        }
      }
    }
    // Если иконки нет, кнопки CC у этого потока нет — ничего не метим:
    // позиционный fallback ошибочно пометил бы громкость.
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

  var SEARCH_STATE_KEY = 'tv:search:v1';

  function searchStateKey() {
    return SEARCH_STATE_KEY + ':' + location.origin + location.pathname;
  }

  function saveSearchState(input, res, q) {
    try {
      sessionStorage.setItem(searchStateKey(), JSON.stringify({
        path: location.origin + location.pathname,
        q: q,
        html: res.innerHTML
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
      if (!st || st.path !== location.origin + location.pathname || !st.q || !st.html) return false;
      var input = document.getElementById('search-field');
      var res = document.getElementById('search-results');
      if (!input || !res) return false;
      input.value = st.q;
      res.innerHTML = st.html;
      res.style.display = 'block';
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
        translators.push({
          id: items[i].getAttribute(attr) || '',
          label: (items[i].innerText || '').replace(/\s+/g, ' ').trim(),
          active: items[i].classList.contains('active') || items[i].classList.contains('act')
        });
      }
    }

    var quality = '';
    try {
      quality = (CDNPlayer.api('quality') || '').replace(/<[^>]*>/g, '').trim();
    } catch (e) {
      /* ignore */
    }
    var video = findVideo();
    var subtitles = [];
    try {
      // PlayerJS держит субтитры не в textTracks, а в своём меню настроек —
      // список собирает prepareSubtitles() и кладёт в кэш.
      for (var si = 0; si < subtitleItemsCache.length; si++) {
        subtitles.push({
          label: subtitleItemsCache[si].label,
          showing: !!subtitleItemsCache[si].active
        });
      }
      if (!subtitles.length && video && video.textTracks) {
        for (var ti = 0; ti < video.textTracks.length; ti++) {
          if (video.textTracks[ti].kind && video.textTracks[ti].kind !== 'subtitles' &&
              video.textTracks[ti].kind !== 'captions') continue;
          subtitles.push({
            label: video.textTracks[ti].label || video.textTracks[ti].language ||
              ('Дорожка ' + (ti + 1)),
            showing: video.textTracks[ti].mode === 'showing'
          });
        }
      }
    } catch (e) {
      /* ignore */
    }
    return {
      translators: translators,
      quality: quality,
      volume: video ? Math.round((video.volume || 0) * 100) : 0,
      muted: video ? !!video.muted : false,
      position: video ? Math.max(0, Math.round(video.currentTime || 0)) : 0,
      duration: video && isFinite(video.duration) ? Math.max(0, Math.round(video.duration)) : 0,
      subtitles: subtitles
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

  // Субтитры PlayerJS живут в его меню настроек (gear → Субтитры),
  // а не в video.textTracks. Открываем это подменю программно,
  // собираем пункты и уже по ним строим нативный диалог.
  var subtitleItemsCache = [];

  function clickGearControl() {
    var gear = document.querySelector('[data-tv-gear]');
    if (!gear) return false;
    window.__tvGearClickSkip = true;
    clickPlayerControl(gear);
    window.__tvGearClickSkip = false;
    return true;
  }

  function findSettingsRow(prefix) {
    var rows = document.querySelectorAll('#player [data-tv-control]');
    for (var i = 0; i < rows.length; i++) {
      var t = (rows[i].innerText || '').replace(/\s+/g, ' ').trim();
      if (t.indexOf(prefix) === 0) return rows[i];
    }
    return null;
  }

  function collectSubtitleItems() {
    var items = [];
    var seen = {};
    var all = document.querySelectorAll('#player *');
    for (var i = 0; i < all.length; i++) {
      var e = all[i];
      var t = (e.innerText || '').replace(/\s+/g, ' ').trim();
      if (t !== 'Русский' && t !== 'откл.') continue;
      var r = e.getBoundingClientRect();
      if (r.width < 150 || r.height < 10) continue;
      if (seen[t]) continue;
      seen[t] = 1;
      var cls = (e.className && e.className.toString) ? e.className.toString() : '';
      items.push({ label: t, active: cls.indexOf('pjs-cdnplayer-active-menu') >= 0 });
    }
    return items;
  }

  // Выбор пункта субтитров: label — точный текст пункта меню PlayerJS
  // («Русский», «откл.» и т.п.), либо индекс для textTracks.
  function setSubtitle(label) {
    var video = findVideo();
    if (video && video.textTracks && video.textTracks.length &&
        typeof label === 'number') {
      try {
        for (var i = 0; i < video.textTracks.length; i++) {
          video.textTracks[i].mode = i === label ? 'showing' : 'hidden';
        }
        return true;
      } catch (e) {
        return false;
      }
    }
    if (!clickGearControl()) return false;
    window.setTimeout(function () {
      var row = findSettingsRow('Субтитры');
      if (!row) { clickGearControl(); return; }
      clickPlayerControl(row);
      window.setTimeout(function () {
        var all = document.querySelectorAll('#player *');
        var best = null;
        for (var j = 0; j < all.length; j++) {
          var e = all[j];
          if ((e.innerText || '').replace(/\s+/g, ' ').trim() !== label) continue;
          var r = e.getBoundingClientRect();
          if (r.width < 30) continue;
          if (!best || r.width > best.w) best = { el: e, w: r.width };
        }
        if (best) clickPlayerControl(best.el);
        else clickGearControl();
        showOsd(label === 'откл.' ? 'Субтитры выключены' : 'Субтитры: ' + label);
      }, 650);
    }, 700);
    return true;
  }

  // Открывает подменю субтитров PlayerJS, собирает пункты в кэш,
  // закрывает меню и просит Kotlin показать нативный диалог.
  function prepareSubtitles() {
    wakePlayerControls();
    window.setTimeout(function () {
      enhancePlayerControls();
      if (!clickGearControl()) {
        postHostMessage({ type: 'subtitlesMenu' });
        return;
      }
      window.setTimeout(function () {
        var row = findSettingsRow('Субтитры');
        if (!row) {
          clickGearControl();
          postHostMessage({ type: 'subtitlesMenu' });
          return;
        }
        clickPlayerControl(row);
        window.setTimeout(function () {
          subtitleItemsCache = collectSubtitleItems();
          clickGearControl();
          window.setTimeout(function () {
            postHostMessage({ type: 'subtitlesMenu' });
          }, 300);
        }, 650);
      }, 700);
    }, 250);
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
    var episode = activeEpisodeInfo();
    clickAjaxItem(el);
    if (episode) {
      restoreEpisodeAfterTranslator(translatorId, episode, time, wasPlaying);
    } else {
      keepPlaybackPosition(time, true, wasPlaying);
    }
  }

  function restoreEpisodeAfterTranslator(translatorId, episode, time, wasPlaying) {
    var attr = RESUME.translatorAttr || 'data-translator_id';
    var started = Date.now();
    var stage = 'waitReady';
    function translatorActive() {
      var active = document.querySelector(RESUME.translator + '.active') ||
        document.querySelector(RESUME.translator + '.act');
      return !!active && (active.getAttribute(attr) || '') === String(translatorId);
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

  function setTranslator(id) {
    if (!RESUME.translator) return false;
    var attr = RESUME.translatorAttr || 'data-translator_id';
    var el = document.querySelector(RESUME.translator + '[' + attr + '="' + id + '"]');
    if (!el) return false;
    if (!el.classList.contains('active') && !el.classList.contains('act')) {
      var video = findVideo();
      var time = video ? video.currentTime : 0;
      var wasPlaying = !!video && !video.paused && !video.ended;
      try {
        switchTranslatorItem(el, time, wasPlaying);
      } catch (e) {
        return false;
      }
    }
    return true;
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

  // Меняет качество. Сначала пробуем прямой PlayerJS API: он не зависит от
  // раскладки полноэкранного плеера и не открывает обрезанное popup-меню.
  // Если API недоступен или качество не найдено, остаётся прежний fallback
  // через шестерёнку PlayerJS.
  function setQuality(name) {
    var currentVideo = findVideo();
    var time = currentVideo ? currentVideo.currentTime : 0;
    var wasPlaying = !!currentVideo && !currentVideo.paused && !currentVideo.ended;

    try {
      if (window.CDNPlayer && typeof window.CDNPlayer.api === 'function') {
        var qualitiesRaw = window.CDNPlayer.api('qualities');
        var qualities = [];
        if (Array.isArray(qualitiesRaw)) {
          qualities = qualitiesRaw;
        } else if (qualitiesRaw != null) {
          qualities = String(qualitiesRaw).split(/[,;|]/);
        }
        var targetIndex = -1;
        var wanted = String(name || '').replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim().toLowerCase();
        for (var qi = 0; qi < qualities.length; qi++) {
          var candidate = String(qualities[qi] || '').replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim().toLowerCase();
          if (candidate && candidate === wanted) {
            targetIndex = qi;
            break;
          }
        }
        if (targetIndex >= 0) {
          window.CDNPlayer.api('quality', targetIndex);
          keepPlaybackPosition(time, true, wasPlaying);
          showOsd('Качество: ' + name);
          return true;
        }
      }
    } catch (e) {
      /* прямой API недоступен — пробуем старый путь через шестерёнку */
    }

    wakePlayerControls();
    window.setTimeout(function () {
      enhancePlayerControls();
      var gear = document.querySelector('[data-tv-gear]');
      if (!gear) return;
      window.__tvGearClickSkip = true;
      clickPlayerControl(gear);
      window.__tvGearClickSkip = false;

      window.setTimeout(function () {
        var rows = document.querySelectorAll('#player [data-tv-control]');
        var qualityRow = null;
        for (var i = 0; i < rows.length; i++) {
          var text = (rows[i].innerText || '').replace(/\s+/g, ' ').trim();
          if (text.indexOf('Качество') === 0) {
            qualityRow = rows[i];
            break;
          }
        }
        if (!qualityRow) return;
        clickPlayerControl(qualityRow);

        window.setTimeout(function () {
          var option = findQualityOption(name);
          if (option) {
            clickPlayerControl(option);
            keepPlaybackPosition(time, true, wasPlaying);
          }
        }, 500);
      }, 450);
    }, 250);
    return true;
  }

  // Пункты подменю качества не получают data-tv-control (PlayerJS
  // перерисовывает их после открытия), поэтому ищем по точному тексту.
  function findQualityOption(name) {
    var player = playerElement();
    if (!player) return null;
    var nodes = player.getElementsByTagName('*');
    var best = null;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.tagName === 'VIDEO' || el.tagName === 'STYLE' || el.tagName === 'SCRIPT') continue;
      var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (text !== name) continue;
      var cursor = '';
      try { cursor = window.getComputedStyle(el).cursor; } catch (e) { continue; }
      if (cursor !== 'pointer') continue;
      if (!isVisible(el)) continue;
      var rect = el.getBoundingClientRect();
      var area = rect.width * rect.height;
      if (!best || area > best.area) best = { el: el, area: area };
    }
    return best ? best.el : null;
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

  /* ---------- Прогресс и «Продолжить» (FR-4) ---------- */

  var RESUME = CONFIG.resume || {};
  var lastProgressSent = 0;
  var resumeInProgress = false;
  var resumeEntry = null;

  function collectProgress() {
    var video = findVideo();
    if (!video) return null;

    var post = RESUME.contentId ? document.querySelector(RESUME.contentId) : null;
    var translator = null;
    if (RESUME.translator) {
      translator = document.querySelector(RESUME.translator + '.active') ||
        document.querySelector(RESUME.translator + '.act');
    }
    var episode = RESUME.episode
      ? document.querySelector(RESUME.episode + '.active')
      : null;

    var subtitle = '';
    try {
      var tracks = video.textTracks || [];
      for (var i = 0; i < tracks.length; i++) {
        if (tracks[i].mode === 'showing') {
          subtitle = (tracks[i].language || '') + '|' + (tracks[i].label || '');
          break;
        }
      }
    } catch (e) {
      /* ignore */
    }

    var titleEl = document.querySelector('.b-post__title');
    var title = titleEl ? (titleEl.innerText || '').trim() : (document.title || '');

    return {
      url: location.href,
      title: title.slice(0, 120),
      content_id: post ? (post.getAttribute('data-post_id') || '') : '',
      kind: location.pathname.split('/')[1] || '',
      season: episode && RESUME.seasonAttr
        ? (episode.getAttribute(RESUME.seasonAttr) || '')
        : '',
      episode: episode && RESUME.episodeAttr
        ? (episode.getAttribute(RESUME.episodeAttr) || '')
        : '',
      translator: translator && RESUME.translatorAttr
        ? (translator.getAttribute(RESUME.translatorAttr) || '')
        : '',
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

    lastProgressSent = now;
    data.type = 'progress';
    postHostMessage(data);
  }

  function findEpisodeItem(entry) {
    var selector = RESUME.episode;
    if (!selector || !entry.season || !entry.episode) return null;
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

  function applySubtitle(entry, video) {
    if (!entry || !entry.subtitle) return;
    var parts = String(entry.subtitle).split('|');
    var language = parts[0] || '';
    var label = parts[1] || '';
    if (!language && !label) return;

    var attempts = 0;
    function tryTrack() {
      var current = video && video.textTracks && video.textTracks.length
        ? video
        : findVideo();
      var tracks = (current && current.textTracks) || [];
      for (var i = 0; i < tracks.length; i++) {
        var track = tracks[i];
        if ((track.language || '') === language && (track.label || '') === label) {
          try { track.mode = 'showing'; } catch (e) { /* ignore */ }
          return;
        }
      }
      if (++attempts <= 3) window.setTimeout(tryTrack, 600);
    }
    tryTrack();
  }

  function tvResume(entry, rewindSeconds) {
    if (!entry || !entry.url) return false;
    if (!TITLE_PAGE.test(location.pathname)) return false;

    resumeEntry = entry;
    resumeInProgress = true;
    var startedAt = Date.now();
    var target = Math.max(0, (Number(entry.time) || 0) - (Number(rewindSeconds) || 0));
    var step = 0;

    function applyTime(video) {
      try {
        video.currentTime = target;
        playerApi('seek', target);
        playPlayer();
      } catch (e) {
        /* ignore */
      }
    }

    function finish() {
      resumeInProgress = false;
      lastProgressSent = 0;
      sendProgress(true);
    }

    // Сайт может перезагрузить поток и сбросить позицию после старта.
    // Держим target ~10 секунд, пока позиция не стабилизируется.
    function startStabilization() {
      var until = Date.now() + 10000;
      var stable = 0;

      function stabilize() {
        var current = findVideo();
        if (current) {
          if (Math.abs(current.currentTime - target) > 8) {
            applyTime(current);
            stable = 0;
          } else {
            stable++;
            if (current.paused && stable >= 2) playPlayer();
          }
        }

        if (Date.now() < until) {
          window.setTimeout(stabilize, 700);
        } else {
          finish();
        }
      }

      stabilize();
    }

    function tick() {
      if (!resumeInProgress) return;
      if (Date.now() - startedAt > 20000) {
        finish();
        return;
      }

      if (step === 0) {
        var translator = null;
        if (RESUME.translator && entry.translator) {
          translator = document.querySelector(
            RESUME.translator + '[' + (RESUME.translatorAttr || 'data-translator_id') +
            '="' + entry.translator + '"]'
          );
        }
        if (translator && !translator.classList.contains('active') &&
            !translator.classList.contains('act')) {
          try { clickAjaxItem(translator); } catch (e) { /* ignore */ }
          step = 1;
          window.setTimeout(tick, 1400);
          return;
        }
        step = 1;
        tick();
        return;
      }

      if (step === 1) {
        var episode = findEpisodeItem(entry);
        if (episode && !episode.classList.contains('active')) {
          try { clickAjaxItem(episode); } catch (e) { /* ignore */ }
          step = 2;
          window.setTimeout(tick, 1600);
          return;
        }
        step = 2;
        tick();
        return;
      }

      if (step === 2) {
        var video = findVideo();
        if (video && video.readyState >= 1 && isFinite(video.duration) && video.duration > 0) {
          applyTime(video);
          step = 3;
          window.setTimeout(tick, 700);
          return;
        }
        window.setTimeout(tick, 300);
        return;
      }

      var current = findVideo();
      if (current && Math.abs(current.currentTime - target) > 5 && !current.seeking) {
        applyTime(current);
      }
      applySubtitle(entry, current);
      startStabilization();
    }

    tick();
    return true;
  }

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

  document.addEventListener('timeupdate', function () {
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
  document.addEventListener('pause', function () { sendProgress(true); }, true);
  document.addEventListener('ended', function () { sendProgress(true); }, true);
  window.addEventListener('pagehide', function () { sendProgress(true); }, true);
  window.addEventListener('beforeunload', function () { sendProgress(true); });

  document.addEventListener('fullscreenchange', function () {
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
    if (target.closest('[data-tv-gear]') || target.closest('[data-tv-gear-hit]')) {
      menuType = 'playerMenu';
    } else if (target.closest('[data-tv-cc]') || target.closest('[data-tv-cc-hit]')) {
      menuType = 'prepareSubtitles';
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

  ensureFocusStyle();
  ensureTouchStyle();
  restoreInputMode();
  ensureCueStyle();
  setupSearchKeep();
  enhancePlayer();
  normalizeLayout();
  window.setTimeout(normalizeLayout, 600);
  window.setTimeout(normalizeLayout, 1800);
  if (!restoreState()) {
    focusTitlePlayer();
  }

  window.setInterval(postPlaybackState, 2000);
  window.setTimeout(postPlaybackState, 1200);
  window.setInterval(keepControlsAwake, 1200);
})();
