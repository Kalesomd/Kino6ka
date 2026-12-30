(function () {
  if (window.__tvFilterInstalled) return;
  window.__tvFilterInstalled = true;

  var CFG = window.__tvFilterConfig || {};
  var PAGES = CFG.pages || [];
  var KEEP_ALWAYS = CFG.keepAlways || [];
  var EXTRA_CSS = CFG.css || [];
  var AD = CFG.adBlock || {};
  var HIDE = AD.hide || [];
  var PLAYER_STRATEGY = AD.playerStrategy || 'skip';

  var root = document.documentElement;
  if (root) root.style.visibility = 'hidden';

  var pageRule = null;
  var revealed = false;
  var styleInstalled = false;

  function installStyle() {
    if (styleInstalled) return;
    styleInstalled = true;
    var style = document.createElement('style');
    style.id = '__tv_filter_style';
    style.textContent =
      'html.tv-filter-on body *:not(.tv-show){display:none!important;}'
      + 'html.tv-filter-on body .tv-hidden{display:none!important;}'
      + 'body .tv-hidden{display:none!important;}'
      // touch-вёрстка сайта резервирует 250/330px под фиксированную шапку
      // (body.active-brand.pp / body.active-brand), хотя шапка остаётся
      // в потоке — чёрная полоса сверху. Селекторы с html- префиксом дают
      // большую специфичность, чем правила сайта, и выигрывают каскад.
      + 'html body.active-brand.pp,html body.active-brand{padding-top:0!important;}'
      + 'html.tv-filter-on body.active-brand.pp.fixed-header.is-touch,html.tv-filter-on body.active-brand.pp.fixed-header{padding-top:0!important;}'
      + 'html body{padding-top:0!important;}'
      // Оценка фильма под плеером не нужна.
      + '.b-post__rating_table{display:none!important;}'
      // Навигация категорий («Фильмы», «Сериалы», …) над каруселью: возвращаем
      // (#topnav-menu раньше прятался hideSelectors). ID-селектор перебивает
      // .tv-hidden, поэтому работает и со старым кэшем удалённых правил.
      + '#topnav-menu{display:block!important;}'
      // Подменю навигации у сайта открывается только по hover; с пульта
      // (и курсором-клавиатурой) нужен показ по фокусу внутри пункта.
      + '#topnav-menu > li:focus-within .b-topnav__sub,#topnav-menu > li:focus-within .b-topnav__sub_inner{display:block!important;}'
      // Кнопка меню приложения слева сверху перекрывает начало навигации.
      // Сдвигаем внутренний список, а не padding у .b-topnav: у него
      // content-box фиксированной ширины 960 при body 1000, и padding
      // расширял шапку до 1060 — страница вылезала вправо (чёрная полоса,
      // навигация за пределами body). width:auto у списка компенсирует
      // сдвиг, поэтому ширина страницы не меняется.
      + '#top-nav .b-topnav{padding-left:0!important;}'
      + '#topnav-menu{margin-left:10vw!important;width:auto!important;}'
      // Текст в поле поиска не должен залезать под иконку лупы.
      + '#search-field{padding-left:38px!important;}'
      // Вход на маленьких экранах целиком не помещается — карточка
      // прокручивается внутри попапа и чуть уменьшена по высоте.
      + '#login-popup{max-height:94vh!important;overflow-y:auto!important;}'
      + '#ps-overlay-wrap{overflow-y:auto!important;}'
      + '@media (max-height:620px){.card{transform:scale(.85)!important;transform-origin:top center!important;}}'
      + (EXTRA_CSS.length ? EXTRA_CSS.join('\n') : '');
    (document.head || root).appendChild(style);
  }

  function matchPage() {
    var path = location.pathname || '/';
    for (var i = 0; i < PAGES.length; i++) {
      try {
        if (new RegExp(PAGES[i].match).test(path)) return PAGES[i];
      } catch (e) {
        /* некорректное правило — пропускаем */
      }
    }
    return null;
  }

  function showSubtree(el) {
    if (!el || el.nodeType !== 1) return;
    el.classList.add('tv-show');
    var kids = el.children;
    for (var i = 0; i < kids.length; i++) showSubtree(kids[i]);
  }

  function showAncestors(el) {
    var node = el.parentElement;
    while (node && node !== root) {
      node.classList.add('tv-show');
      node = node.parentElement;
    }
  }

  function hideMatches(scope) {
    if (!scope || !scope.querySelectorAll) return;
    for (var i = 0; i < HIDE.length; i++) {
      var selector = HIDE[i];
      try {
        if (scope.matches && scope.matches(selector)) scope.classList.add('tv-hidden');
        var found = scope.querySelectorAll(selector);
        for (var j = 0; j < found.length; j++) found[j].classList.add('tv-hidden');
      } catch (e) {
        /* невалидный селектор — пропускаем */
      }
    }
  }

  function applyAllowList() {
    for (var i = 0; i < pageRule.keep.length; i++) {
      var nodes;
      try {
        nodes = document.querySelectorAll(pageRule.keep[i]);
      } catch (e) {
        continue;
      }
      for (var j = 0; j < nodes.length; j++) {
        showSubtree(nodes[j]);
        showAncestors(nodes[j]);
      }
    }
    for (var k = 0; k < KEEP_ALWAYS.length; k++) {
      var always;
      try {
        always = document.querySelectorAll(KEEP_ALWAYS[k]);
      } catch (e) {
        continue;
      }
      for (var m = 0; m < always.length; m++) {
        showSubtree(always[m]);
        showAncestors(always[m]);
      }
    }
  }

  function isAlwaysKeep(el) {
    for (var i = 0; i < KEEP_ALWAYS.length; i++) {
      try {
        if (el.closest && el.closest(KEEP_ALWAYS[i])) return true;
      } catch (e) {
        /* ignore */
      }
    }
    return false;
  }

  function reveal() {
    if (revealed) return;
    revealed = true;
    if (root) root.style.visibility = '';
  }

  // Сайт в touch-раскладке резервирует padding-top у body под «фиксированную»
  // шапку (250px), хотя шапка в потоке, — чёрная полоса сверху на секунды,
  // пока не сработают разовые правки. На части устройств (магнитолы) сайт
  // выставляет отступ позже и/или инлайн !important — CSS-переопределения
  // тогда недостаточно. Поэтому держим padding-top:0 инлайн-приоритетом
  // постоянно: при старте, по мутации body и по таймеру. Инлайн !important
  // перебивает любые правила и инлайн-значения сайта.
  function enforceBodyPadding() {
    var b = document.body;
    if (!b || !b.style) return;
    try {
      if (b.style.getPropertyValue('padding-top') !== '0px') {
        b.style.setProperty('padding-top', '0px', 'important');
      }
    } catch (e) { /* ignore */ }
  }

  var enforceQueued = false;
  function queueEnforce() {
    if (enforceQueued) return;
    enforceQueued = true;
    var run = function () { enforceQueued = false; enforceBodyPadding(); };
    if (window.requestAnimationFrame) window.requestAnimationFrame(run);
    else window.setTimeout(run, 0);
  }

  function apply() {
    if (!document.body) return false;
    installStyle();

    pageRule = matchPage();
    if (pageRule) {
      document.documentElement.classList.add('tv-filter-on');
      applyAllowList();
    }

    hideMatches(document.body);
    enforceBodyPadding();
    return true;
  }

  /* ---------- Динамически добавленные блоки ---------- */

  var observer = new MutationObserver(function (mutations) {
    for (var i = 0; i < mutations.length; i++) {
      var added = mutations[i].addedNodes;
      for (var j = 0; j < added.length; j++) {
        var node = added[j];
        if (!node || node.nodeType !== 1) continue;

        if (pageRule) {
          var insideKept = node.closest && node.closest('.tv-show');
          if (insideKept || isAlwaysKeep(node)) showSubtree(node);
        }
        hideMatches(node);
      }
    }
  });

  var bodyObserver = new MutationObserver(function () { queueEnforce(); });

  function ensureStyle() {
    if (document.getElementById('__tv_filter_style')) return;
    styleInstalled = false;
    installStyle();
  }

  function startObserver() {
    if (!document.body) return;
    observer.observe(document.body, { childList: true, subtree: true });
    try {
      bodyObserver.observe(document.body, { attributes: true, attributeFilter: ['style', 'class'] });
    } catch (e) { /* ignore */ }
    enforceBodyPadding();
    // Подстраховка на случай, если мутацию пропустили: дешёвая проверка раз в 800 мс.
    window.setInterval(function () {
      enforceBodyPadding();
      // Сайт на touch-шаблоне иногда пересобирает head и удаляет наш style —
      // возвращаем его, чтобы фильтр и скрытие лишних блоков не пропадали.
      ensureStyle();
      if (pageRule && root && !root.classList.contains('tv-filter-on')) {
        root.classList.add('tv-filter-on');
      }
    }, 800);
  }

  /* ---------- L4: реклама в плеере ---------- */

  function fixPlayerAds() {
    if (!pageRule || pageRule.name !== 'title' || PLAYER_STRATEGY === 'none') return;

    var skipButtons = document.querySelectorAll(
      '.ad-skip,.skip-ad,#skip-ad,.preroll-skip,[class*="skip"][class*="ad"]'
    );
    for (var i = 0; i < skipButtons.length; i++) {
      var button = skipButtons[i];
      var rect = button.getBoundingClientRect();
      if (rect.width > 4 && rect.height > 4) {
        try { button.click(); } catch (e) { /* ignore */ }
      }
    }

    var player = document.querySelector('#player');
    if (!player) return;
    var ads = player.querySelectorAll('[class*="advert"],[id*="advert"],.b-player-ad');
    for (var j = 0; j < ads.length; j++) ads[j].classList.add('tv-hidden');
  }

  /* ---------- Popup-защита (L2) ---------- */

  try {
    window.open = function () { return null; };
  } catch (e) {
    /* ignore */
  }

  document.addEventListener('click', function (event) {
    var link = event.target && event.target.closest
      ? event.target.closest('a[target="_blank"]')
      : null;
    if (link) link.removeAttribute('target');
  }, true);

  /* ---------- Запуск ---------- */

  // Стиль ставим сразу при выполнении скрипта (document start), не дожидаясь
  // DOMContentLoaded: иначе сайт успевает применить свой padding-top:250px,
  // и чёрная полоса мигает при загрузке каждой страницы.
  try { installStyle(); } catch (e) { /* ignore */ }

  function start() {
    try {
      apply();
    } catch (e) {
      /* фильтр не должен ломать страницу */
    }
    startObserver();
    reveal();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', start, { once: true });
  } else {
    start();
  }

  // Сайт достраивает вёрстку после DOMContentLoaded — повторяем.
  window.setTimeout(function () {
    try { apply(); } catch (e) { /* ignore */ }
    reveal();
  }, 1000);

  // Страховка: страница не должна остаться скрытой.
  window.setTimeout(reveal, 2500);

  if (PLAYER_STRATEGY !== 'none') {
    window.setInterval(fixPlayerAds, 1000);
  }
})();
