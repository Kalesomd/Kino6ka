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

    var active = document.activeElement;
    var player = playerElement();
    if (player && active === player) {
      if (direction === 'left' || direction === 'right') {
        wakePlayerControls();
        var step = CONFIG.seekStep || 10;
        media('seek', direction === 'right' ? step : -step);
        return true;
      }
      if (direction === 'up') {
        // Вверх с плеера — нативное меню (в т.ч. настройки на пультах
        // без отдельной кнопки). Вниз открывает панель управления.
        window.__tvLastFocus = active;
        try {
          window.tvHost.postMessage(JSON.stringify({ type: 'focusMenu' }));
        } catch (e) {
          /* ignore */
        }
        return true;
      }
      if (direction === 'down') {
        try { player.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) { /* ignore */ }
        wakePlayerControls();
        window.setTimeout(function () {
          enhancePlayerControls();
          var first = player.querySelector('[data-tv-control]');
          if (first) {
            focusElement(first);
            try { first.scrollIntoView({ block: 'nearest', inline: 'nearest' }); } catch (e) { /* ignore */ }
          }
        }, 260);
        return true;
      }
    }

    // Вверх с самого верха — нативная иконка меню (пульты без кнопки настроек).
    if (direction === 'up') {
      var activeRect = active && active.getBoundingClientRect ? active.getBoundingClientRect() : null;
      var atTop = !active || active === document.body || active === document.documentElement ||
        (activeRect && activeRect.top <= 4 && (window.scrollY || 0) <= 4);
      if (atTop) {
        window.__tvLastFocus = active;
        try {
          window.tvHost.postMessage(JSON.stringify({ type: 'focusMenu' }));
        } catch (e) {
          /* ignore */
        }
        return true;
      }
    }

    var activeControl = active && active.getAttribute && active.getAttribute('data-tv-control');

    // Во время видео ←/→ перематывают, если фокус не на панели/меню плеера.
    if ((direction === 'left' || direction === 'right') && !activeControl && isAnyVideoPlaying()) {
      wakePlayerControls();
      var seekStep = CONFIG.seekStep || 10;
      media('seek', direction === 'right' ? seekStep : -seekStep);
      return true;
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
      if (!target) return false;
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

  /* ---------- Панель управления плеером ---------- */

  function wakePlayerControls() {
    var player = playerElement();
    if (!player) return;
    var rect = player.getBoundingClientRect();
    var x = rect.left + rect.width / 2;
    var y = rect.top + rect.height / 2;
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

  // PlayerJS не даёт классов кнопкам, поэтому находим кликабельные элементы
  // по курсору и размеру и делаем их доступными для D-pad.
  function enhancePlayerControls() {
    var player = playerElement();
    if (!player) return;

    var playerRect = player.getBoundingClientRect();
    var nodes = player.getElementsByTagName('*');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (el.getAttribute('data-tv-control')) continue;
      if (el.tagName === 'VIDEO' || el.tagName === 'IFRAME' || el.tagName === 'STYLE') continue;

      var rect = el.getBoundingClientRect();
      if (rect.width < 16 || rect.height < 16) continue;

      var cursor = '';
      try { cursor = window.getComputedStyle(el).cursor; } catch (e) { continue; }
      if (cursor !== 'pointer') continue;

      var text = (el.innerText || '').replace(/\s+/g, ' ').trim();
      if (/premium|премиум/i.test(text)) continue;
      // Шкалу перемотки не фокусируем: перемотка — стрелками на плеере.
      if (rect.width > 200 && rect.height < 24) continue;
      // Внутри уже размеченного пункта меню отдельные подписи не нужны.
      if (el.closest && el.closest('[data-tv-control]')) continue;

      el.setAttribute('tabindex', '0');
      el.setAttribute('data-tv-control', '1');
    }

    markFullscreenControl(player, playerRect);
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
    if (gear) gear.el.setAttribute('data-tv-gear', '1');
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
    return {
      translators: translators,
      quality: quality,
      volume: video ? Math.round((video.volume || 0) * 100) : 0,
      muted: video ? !!video.muted : false
    };
  }

  function setTranslator(id) {
    if (!RESUME.translator) return false;
    var attr = RESUME.translatorAttr || 'data-translator_id';
    var el = document.querySelector(RESUME.translator + '[' + attr + '="' + id + '"]');
    if (!el) return false;
    if (!el.classList.contains('active') && !el.classList.contains('act')) {
      var video = findVideo();
      var time = video ? video.currentTime : 0;
      try { el.click(); } catch (e) { return false; }
      keepPlaybackPosition(time);
    }
    return true;
  }

  // После смены перевода/качества плеер перезагружает поток с нуля.
  // Возвращаем позицию и запускаем воспроизведение.
  function keepPlaybackPosition(time) {
    var started = Date.now();
    var applied = 0;

    function tick() {
      var video = findVideo();
      if (video && video.readyState >= 1) {
        if (Math.abs(video.currentTime - time) > 5) {
          try {
            video.currentTime = time;
            playerApi('seek', time);
            playPlayer();
          } catch (e) {
            /* ignore */
          }
          applied++;
        } else if (video.paused) {
          playPlayer();
        }
      }
      if (Date.now() - started < 8000 && applied < 2) {
        window.setTimeout(tick, 700);
      }
    }

    window.setTimeout(tick, 700);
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
    playerApi('volume', value);
    return true;
  }

  // Открывает настройки PlayerJS → «Качество» и кликает нужный пункт.
  function setQuality(name) {
    var currentVideo = findVideo();
    var time = currentVideo ? currentVideo.currentTime : 0;
    wakePlayerControls();
    window.setTimeout(function () {
      enhancePlayerControls();
      var gear = document.querySelector('[data-tv-gear]');
      if (!gear) return;
      clickPlayerControl(gear);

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
            keepPlaybackPosition(time);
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
    if (!window.tvHost || typeof window.tvHost.postMessage !== 'function') return;

    var now = Date.now();
    if (!force && now - lastProgressSent < 5000) return;

    var data = collectProgress();
    if (!data) return;
    if (!force && data.time < 1) return;

    lastProgressSent = now;
    data.type = 'progress';
    try {
      window.tvHost.postMessage(JSON.stringify(data));
    } catch (e) {
      /* ignore */
    }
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
          try { translator.click(); } catch (e) { /* ignore */ }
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
          try { episode.click(); } catch (e) { /* ignore */ }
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

  function enhancePlayer() {
    var player = playerElement();
    if (!player) return;
    if (!player.hasAttribute('tabindex')) player.setAttribute('tabindex', '0');
    player.setAttribute('data-tv-player', '1');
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
      playPlayer();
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
      + 'html body.tv-dpad [data-tv-player]:focus{outline:3px solid #ff7a1a!important;outline-offset:2px!important;}'
      // Карусель: вместо рамки вокруг текста — оранжевые полосы
      // сверху и снизу постера (cover-блок карточки).
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item{position:relative!important;}'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item-cover{position:relative!important;}'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item:focus,'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item :focus{outline:none!important;}'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item:focus-within .b-content__inline_item-cover::before,'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item:focus-within .b-content__inline_item-cover::after{content:"";position:absolute;left:0;right:0;height:4px;background:#ff7a1a;border-radius:2px;pointer-events:none;}'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item:focus-within .b-content__inline_item-cover::before{top:0;}'
      + 'html body.tv-dpad .b-newest_slider .b-content__inline_item:focus-within .b-content__inline_item-cover::after{bottom:0;}';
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
      + 'body.tv-touch .b-newest_slider .cntrl{width:' + control + 'px!important;}';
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

  document.addEventListener('timeupdate', function () { sendProgress(false); }, true);
  document.addEventListener('pause', function () { sendProgress(true); }, true);
  document.addEventListener('ended', function () { sendProgress(true); }, true);
  window.addEventListener('pagehide', function () { sendProgress(true); }, true);
  window.addEventListener('beforeunload', function () { sendProgress(true); });

  document.addEventListener('fullscreenchange', function () {
    if (!window.tvHost || typeof window.tvHost.postMessage !== 'function') return;
    try {
      window.tvHost.postMessage(JSON.stringify({
        type: 'fullscreenState',
        fullscreen: !!document.fullscreenElement
      }));
    } catch (e) {
      /* ignore */
    }
  });

  /* ---------- Тач-жесты на видео ---------- */

  var videoTapStart = null;
  var videoTapTimer = 0;
  var videoLastTapAt = 0;

  function isVideoTouchArea(x, y) {
    var player = playerElement();
    if (!player) return false;
    var rect = player.getBoundingClientRect();
    if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return false;
    // Нижняя полоса — панель управления, её не перехватываем.
    return y <= rect.top + rect.height * 0.78;
  }

  function onVideoTouchStart(event) {
    videoTapStart = null;
    var player = playerElement();
    if (!player || !event.touches || event.touches.length !== 1) return;
    var target = event.target;
    if (target && target.closest && target.closest('[data-tv-control]')) return;

    var touch = event.touches[0];
    if (!isVideoTouchArea(touch.clientX, touch.clientY)) return;
    videoTapStart = { x: touch.clientX, y: touch.clientY, time: Date.now() };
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
    handleVideoTap();
  }

  function handleVideoTap() {
    var now = Date.now();
    if (now - videoLastTapAt < 320) {
      videoLastTapAt = 0;
      if (videoTapTimer) {
        window.clearTimeout(videoTapTimer);
        videoTapTimer = 0;
      }
      requestFullscreenToggle();
      return;
    }
    videoLastTapAt = now;
    if (videoTapTimer) window.clearTimeout(videoTapTimer);
    videoTapTimer = window.setTimeout(function () {
      videoTapTimer = 0;
      videoLastTapAt = 0;
      media('toggle');
      wakePlayerControls();
    }, 280);
  }

  function requestFullscreenToggle() {
    if (window.tvHost && typeof window.tvHost.postMessage === 'function') {
      try {
        window.tvHost.postMessage(JSON.stringify({ type: 'fullscreen' }));
        return;
      } catch (e) {
        /* fallback ниже */
      }
    }
    var player = playerElement();
    try {
      if (document.fullscreenElement) {
        document.exitFullscreen();
      } else if (player && player.requestFullscreen) {
        player.requestFullscreen();
      }
    } catch (e) {
      /* ignore */
    }
  }

  document.addEventListener('touchstart', onVideoTouchStart, true);
  document.addEventListener('touchend', onVideoTouchEnd, true);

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
  window.__tvSetVolume = setVolume;
  window.__tvSetQuality = setQuality;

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
  window.setInterval(keepControlsAwake, 1200);
})();
