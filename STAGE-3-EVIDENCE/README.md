# STAGE-3-EVIDENCE — доказательства этапа 3

Краткие обезличенные доказательства проверок этапа 3 (поиск и история запросов,
проверка зеркал, плотность каталога, фильтры, ошибки/восстановление). В каталоге
нет APK, полных БД, файлов ключей/подписи, cookie, токенов и больших логов.
Все запросы, настройки и данные в снимках — синтетические/гостевые; вход на сайт
не выполнялся. Cookie в протоколах указана только фактом наличия.

## Сборка и тесты

- [build-and-tests.txt](protocols/build-and-tests.txt) — финальная временная сборка
  (без секретов), версия 1.0.33/10033, хеши APK/test APK, подпись, 63 JVM-теста,
  lint 126 warnings/0 errors, `node --check`.
- [jvm-tests.txt](protocols/jvm-tests.txt) — состав JVM-тестов (включая новый
  локальный стенд зеркал `MirrorProbeTest`, `SearchHistoryRulesTest`, `UrlPolicyTest`).
- [instrumentation-touch.txt](protocols/instrumentation-touch.txt) — 42/42 на
  `Stage3_Touch_API30` (800×454, Android 11, WebView 91).
- [instrumentation-tv.txt](protocols/instrumentation-tv.txt) — 42/42 на
  `Stage3_TV_API31` (1920×1080, Android TV 12, WebView 91, пульт/D-pad).
- [instrumentation-api28.txt](protocols/instrumentation-api28.txt) — 42/42 на
  `Stage3_API28` (800×454, Android 9, WebView 66).
- [update-v1-to-v2.txt](protocols/update-v1-to-v2.txt) — T65: обновление поверх
  Stage 2, миграция SQLite 1→2, сохранность таблиц/данных/настроек/cookie/WebStorage.
- [fresh-v2.txt](protocols/fresh-v2.txt) — T66: чистая установка/схема 2, битые и
  неполные БД без автоматического удаления.
- [mirror-live.txt](protocols/mirror-live.txt) — T72–T74: живые замеры пяти зеркал,
  целевая страница, отмена и протокол тестового стенда статусов/редиректов/таймаутов.

## Снимки экрана

Сняты на одноразовых AVD в гостевом режиме; запросы «Matrix», «zzzzxxyyqq12345»
и тестовые данные синтетические. Снимки сделаны на сборочном кадре
`633b839fbe999725c827d2edeeb9a534983fd8a80b06e7b98136195119538180`;
финальный APK `206b2a08...` отличается только закрытием SQLite-соединения в
`onDestroy` (см. отчёт, раздел 8); все 42 инструментальных теста на финальном APK
пройдены на трёх профилях.

| Файл | Что подтверждает |
|---|---|
| [tv-home-density-7.png](screenshots/tv-home-density-7.png) | T75: 7 колонок на TV 1920×1080, читаемые названия, нет горизонтальной прокрутки |
| [touch-density-clamped-toast.png](screenshots/touch-density-clamped-toast.png) | T76: на 800×454 выбор 7 ограничен безопасными 5 с понятным сообщением |
| [touch-density-effective-5.png](screenshots/touch-density-effective-5.png) | T76: фактические 5 колонок на 800×454, карточки и текст не перекрываются |
| [touch-search-results.png](screenshots/touch-search-results.png) | T67: реальная выдача сайта по «Matrix» |
| [touch-search-history.png](screenshots/touch-search-history.png) | T69/T70: история поиска в нативном диалоге, строки, «Удалить», «Очистить» |
| [touch-search-empty.png](screenshots/touch-search-empty.png) | Пустая выдача поиска: запрос и «Изменить запрос»/«Назад» |
| [touch-series-popular.png](screenshots/touch-series-popular.png) | T78: «Популярные + Сериалы» на реальном сайте |
| [touch-catalog-empty-filters.png](screenshots/touch-catalog-empty-filters.png) | T78: пустая выдача каталога с активными фильтрами и «Сбросить фильтры» |
| [tv-catalog-empty-filters.png](screenshots/tv-catalog-empty-filters.png) | T78 на TV: «Сериалы · Лучшие · Боевики · 1910», сброс и Back |
| [tv-mirror-before.png](screenshots/tv-mirror-before.png) | T72: диалог зеркал, «Проверить», состояние «не проверено» |
| [tv-mirror-checking.png](screenshots/tv-mirror-checking.png) | T72: прогресс «проверяется…» и частичные результаты, UI отвечает |
| [tv-mirror-results.png](screenshots/tv-mirror-results.png) | T72/T73: пять результатов, статусы, HTTP-код, задержка, конечный хост/редирект |
| [touch-mirror-target-before.png](screenshots/touch-mirror-target-before.png) | Проверка из поиска: отдельные строки «Главная» и «Страница» до проверки |
| [touch-mirror-target-results.png](screenshots/touch-mirror-target-results.png) | Главная — «требуется проверка в браузере», целевая страница — «доступно» |
| [touch-error-offline.png](screenshots/touch-error-offline.png) | T81: офлайн-ошибка с «Повторить»/«Назад»/«Выбрать зеркало» |
| [touch-error-404.png](screenshots/touch-error-404.png) | T81: HTTP 404 на карточке с контекстом и действиями |
| [touch-home-fresh.png](screenshots/touch-home-fresh.png) | Чистый запуск: сайт открывается, проверочная страница не выдаётся за ошибку |

Примечание: для T73/T81 воспроизводимые HTTP 403/404/5xx/timeout/проверочная
страница и пустая выдача покрыты автотестами (`Stage3ErrorUiInstrumentedTest`,
`Stage3WebViewInstrumentedTest`, `MirrorProbeTest`, `MirrorProbeInstrumentedTest`)
с изолированной подменой основного документа/локальным стендом; на реальном сайте
подтверждены 404, офлайн, проверочная страница и пустая выдача каталога/поиска.

## Закрытие замечаний этапа 3 (финальная сборка 73875894...)

Новые материалы относятся к исправлению незавершённой загрузки и сценариям
T70/T74/T78/T80/T82; файлы выше сохранены как история первого прогона этапа 3.
Финальный APK: SHA-256 `73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`
(7 464 143 Б); androidTest APK `d577185060022ef53227724244883821d7672f08220822bdf9350227d57df6c7`.
Итог: 63 JVM-теста, 45/45 инструментальных на TV API 31, touch API 30 и API 28,
lint 0 errors/126 warnings, `node --check` OK.

- [protocols/closure-build-and-tests.txt](protocols/closure-build-and-tests.txt) — сборка,
  хеши, версии, 45/45 на трёх профилях.
- [protocols/closure-incomplete-load.txt](protocols/closure-incomplete-load.txt) —
  исправление `INCOMPLETE_LOAD`: поиск/каталог без карточек и маркера пустой выдачи,
  позднее появление карточек/пустой выдачи, сохранение цели и «Повторить».
- [protocols/closure-t70.txt](protocols/closure-t70.txt) — живой T70 (touch API 30): поиск → карточка → Back: запрос, 9 результатов, scrollY=382 и фокус на исходной карточке; на TV/API28 полный live не выполнялся.
- [protocols/closure-t74.txt](protocols/closure-t74.txt) — живой T74 (touch API 30): ручной выбор зеркала из поиска и карточки, перенос path/query в URL WebView, предупреждение при тестовой сессии, «Проверить» без переключения. **Ограничение:** hdrezka.fi ответил HTTP 404 на поиск (снимок показывает экран ошибки, не выдачу), а снимок карточки пустой — успешная загрузка содержимого не подтверждена; внешняя недоступность страницы не является дефектом переноса адреса. Добавлен исходный снимок [screenshots/closure/closure-t74-card-dialog.png](screenshots/closure/closure-t74-card-dialog.png) (без личных данных).
- [protocols/closure-t78.txt](protocols/closure-t78.txt) — живой T78 (touch API 30): «Популярные + Сериалы», сброс года/жанра по отдельности через штатную форму «Лучшие» (`/series/best/action/`, `/series/best/2024/`), полный сброс (`/series/best/`), пустая выдача и ограничение сайта; на TV/API28 полный live не выполнялся.
- [protocols/closure-t80.txt](protocols/closure-t80.txt) — живой T80 (touch API 30) + стенд: Play 2 касания, «Продолжить» 2 касания (возобновление 50.42 с), трейлер, закладка без запуска/перехвата плеера; сообщение сайта о недоступном переводе проверено симуляцией штатного обработчика (live-контент с недоступным переводом без входа не найден — граница указана, T80 частично; на TV/API28 полный live не выполнялся).
- [protocols/closure-t82.txt](protocols/closure-t82.txt) — живой T82 (touch API 30): каталог `/series/page/2/?filter=popular` → офлайн → ошибка на карточке → сеть → «Повторить» открывает карточку → Back восстанавливает страницу/фильтр/scrollY=167.33/фокус, history.length 22→23 без дублей; на TV/API28 полный live не выполнялся.

Полные живые сценарии T70/T74/T78/T82 выполнены только на touch API 30; на TV
API 31 и API 28 — только отдельные инструментальные тесты, JVM-тесты и анализ
кода (см. `STAGE-3-REPORT.md` §6.1 и `STAGE-3-CLOSURE-REPORT.md` §2.1).

Снимки closure-сценариев: [screenshots/closure/](screenshots/closure/) —
`closure-t70-*`, `closure-t74-*` (включая исходный `closure-t74-card-dialog.png`),
`closure-t78-*`, `closure-t80-*`, `closure-t82-*`.
Снимки сделаны на сборочном кадре с тем же SHA-256 APK `73875894...`
(рабочая копия имела идентичный shasum APK). В T80 снимок
`closure-t80-premium-stand.png` — стендовая симуляция сообщения сайта, не live-ответ;
в T74/T80 используются только синтетические/гостевые данные, cookie и значения
не выводятся.
