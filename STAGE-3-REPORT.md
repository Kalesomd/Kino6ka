# STAGE-3-REPORT — поиск, каталог, фильтры, зеркала и ошибки

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
один `MainActivity`, один основной `WebView` + PlayerJS, текущая SQLite-библиотека,
без новых зависимостей и без изменения версии/подписи. Коммиты, теги и релизы не
создавались. Отчёт не означает приёмку владельцем; частичные проверки указаны явно.
**Закрытие замечаний этапа 3:** финальная сборка APK SHA-256
`73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`
(см. раздел 9 и `STAGE-3-CLOSURE-REPORT.md`); прежний хеш `206b2a08...` из
первого прогона заменён исправлением незавершённой загрузки.

## 1. Итог по 3.2–3.6 и 3.10

| Пункт | Что реализовано | Статус |
|---|---|---|
| 3.2 Проверка зеркал | В диалоге выбора зеркала добавлена кнопка «Проверить»; проверяются только HTTPS-хосты `allowedHosts` (главная и отдельно целевая страница при открытии из поиска/каталога/карточки). Показываются «не проверено»/«проверяется»/«доступно»/«недоступно»/«требуется проверка в браузере», HTTP-код, задержка, конечный хост/разрешённый редирект. HEAD + один ограниченный GET при 200/403/405/501, без cookies/авторизации, таймауты 3,5–4 с, не более 3 параллельных запросов, пакет ≤9,5 с, редиректы ≤3 только HTTPS и allow-list, отмена при закрытии диалога. Проверка не меняет активное зеркало/`lastMirror`/страницу/cookies/WebView и не запускает автосмену. | **реализовано и проверено** (живой сайт на TV/touch + JVM/инструментальный стенд, 8 JVM + 3 инструментальных теста; T72–T74) |
| 3.3 Поиск и история | Нативный ввод с историей последних 20 уникальных запросов в SQLite (`search_history`, схема 2), нормализация пробелов/регистра для сравнения, показ в исходном регистре, лимит 120 Unicode-символов без разрыва суррогатной пары, сохранение только при явном «Найти»/выборе строки, удаление строки, очистка с подтверждением, без влияния на историю просмотров/избранное. Кириллица/латиница/вставка передаются в `__tvSearch` точно, без двойного кодирования. Возврат из карточки/пересоздание Activity/ошибка сохраняют запрос/маршрут/черновик; пустая выдача показывает запрос и «Изменить запрос»; запрос не пишется в логи и не попадает в «Последнюю страницу». | **реализовано и проверено** (SQLite 1→2, UI-тесты, WebView JS, живой поиск и пустая выдача; T65–T71, T82) |
| 3.4 Плотность каталога | Настройка «Карточек в ряду»: «Как на сайте» (по умолчанию), 3–7. Применяется только на `home`/`catalog` через CSS-grid после штатного DOM и AJAX-обновлений, без изменения ссылок/порядка/обработчиков. Смена применяется сразу, сохраняется после перезапуска, удерживает видимую карточку/фокус/прокрутку. На 800×454 (≈533 dp) безопасный максимум — 5 колонок (сайт сам показывает 5), выбор 6/7 заменяется на 5 с сообщением и сохраняется для широкого экрана. При изменении селекторов — штатная вёрстка и безопасная диагностика `selector_miss` без падения. | **реализовано и проверено** (TV 7 колонок, touch clamp 7→5 + сообщение, JS-тесты fallback/фокуса/исключений; T75–T77) |
| 3.5 Карточка и путь к Play | Промежуточный экран не добавлялся: на touch «результаты поиска → карточка → Play» = 2 касания; в closure-прогоне видео реально воспроизводилось (`paused=false`, `readyState=4`, время шло), «Продолжить» из меню (2 касания) вернуло позицию 50.42 с, трейлер открылся и безопасно закрылся, звезда избранного не запускает видео и не перехватывает плеер. | **реализовано; T80 частично**: Play/«Продолжить»/трейлер/закладка проверены live на touch; недоступный перевод — только стендовая симуляция сообщения сайта и Back (живой ответ сайта без входа не получен); путь «Продолжить» через историю отдельно не замерялся; T53/T55 этапа 2 остаются частичными |
| 3.6 Фильтры и пустой результат | Используются штатные URL/обработчики сайта: `?filter=last|popular|soon|watching` + `/page/N/` и «Лучшие» с жанром/годом в пути `/best/<genre>/<year>/` (+ `/page/N/`). Сайт не сочетает `filter` с `best/...` — подтверждённый максимум 2 параметра; третий не обещается. Параметры/страница/прокрутка/фокус сохраняются при переходе в карточку и Back; повтор не дублирует. Пустая выдача каталога (сайт отдаёт её с HTTP 404 и текстом «Ничего не можем найти…») распознаётся как пустая с активными фильтрами и «Сбросить фильтры»; поиск — с запросом и «Изменить запрос». | **реализовано и проверено** (живой сайт + синтетические тесты; T78–T79; ограничение сайта зафиксировано в SPEC/README/отчёте) |
| 3.10 Ошибки и восстановление | Различаются офлайн, DNS/TLS/timeout, HTTP 403/404/5xx, проверочная страница HTTP 200 и пустая выдача; текст содержит контекст («Главная», «Поиск», «Каталог», «Карточка») и действия «Повторить»/«Назад»/«Выбрать зеркало». Повтор открывает сохранённую цель с query/фильтрами, а не предыдущий `webView.url`; ошибка не становится «Последней страницей» и не стирает данные. HTTP 403 и проверочная страница не запускают автосмену зеркал; проверка сайта не обходится. | **реализовано и проверено** (автотесты UI/JS/классификатора на изолированных «тестовых ответах» + живой офлайн/404/пустая выдача; T81–T82; T58 в части реальных 403/5xx сайта остаётся частичной) |

Открытые/частичные проверки этапа 2 (T53, T55, T58, T61, T62) не объявляются
пройденными без нового фактического прогона.

## 2. Исходное состояние, окружение, сборки и обновление поверх этапа 2

- **Git:** HEAD `028411883fab8aa7c16ee73fa84914317d55e2ba` (`1.0.33`); в рабочем
  дереве уже были незакоммиченные изменения и отчёты этапа 2. Коммиты, push, теги,
  релизы и установка на реальные устройства не выполнялись; `example/`, ключи,
  прежние отчёты/доказательства не изменялись. Итоговый `git status --short` и
  `git diff --check` проверены перед сдачей (см. ниже).
- **Инструменты:** JDK 21.0.10 (Android Studio JBR), Gradle 9.4.1, Kotlin 2.3.0,
  Android SDK build-tools 37.0.0, platform-tools 37.0.0, Emulator 37.3.10.0,
  Node 24.14.1, sqlite3 3.50.6; образ API 24 в SDK отсутствует — использован
  ближайший старый WebView на API 28.
- **Базовая сборка Stage 2:** `/tmp/stage3-baseline.kdz5Me/android`, APK SHA-256
  `3395dfac23b07651de3d2014e3e28461d59d1f1349af5e5f4b3805cc9b515893`
  (7 359 890 Б), 1.0.33/10033, debug-подпись `CN=Android Debug`
  (`78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`),
  `BUILD SUCCESSFUL`, 48 JVM-тестов, 108 lint warning/0 errors.
- **Финальная сборка после закрытия замечаний:** временная копия
  `/tmp/stage3-closure-final2.xbqWw2/android` (rsync без `build/`, `.gradle`,
  `keystore.properties`, `local.properties`, ключей);
  `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
  → `BUILD SUCCESSFUL`; **63 JVM-теста** (0 сбоев), **lint 126 warnings / 0 errors**,
  `node --check tvkeys.js` и `uifilter.js` — OK.
  - Финальный APK: SHA-256 `73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`
    (7 464 143 Б), версия 1.0.33/10033, debug-подпись
    `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
  - androidTest APK: SHA-256 `d577185060022ef53227724244883821d7672f08220822bdf9350227d57df6c7`
    (667 153 Б).
  - Причина отличия от первого прогона (`206b2a08...`): исправлен дефект
    незавершённой загрузки поиска/каталога (`INCOMPLETE_LOAD`, раздел 9), добавлены
    тесты; закрытие `libraryStore` в `onDestroy` и прочие исправления сохранены.
  - Снимки прежнего прогона (`screenshots/*.png`, кроме `screenshots/closure/`)
    сняты на сборочном кадре `633b839f...`; новые снимки
    `screenshots/closure/*` — на сборочном кадре с тем же SHA-256 APK
    `73875894...` (проверено shasum рабочей копии). Все **45 инструментальных
    тестов** на финальном APK пройдены на TV, touch и API 28.
- **Одноразовые AVD (созданы заново; пользовательские AVD не затрагивались; после проверок остановлены и удалены):**
  - `Stage3C_TV_API31`: Android 12 (API 31), google-tv, arm64-v8a, 1920×1080,
    плотность 320 (960×540 dp), пульт/D-pad, WebView 91.0.4472.114.
  - `Stage3C_Touch_API30`: Android 11 (API 30), google_apis, arm64-v8a, 800×454,
    плотность 240 (≈533×303 dp), сенсорный ввод, WebView 91.0.4472.114.
  - `Stage3C_API28`: Android 9 (API 28), google_apis, arm64-v8a, 800×454,
    плотность 240, WebView 66.0.3359.158 (замена отсутствующего образа API 24).
  - (Первые одноразовые AVD `Stage3_TV_API31`/`Stage3_Touch_API30`/`Stage3_API28`
    использовались в первом прогоне и также удалены.)
- **Инструментальные тесты (финальная сборка 73875894...):** **45/45** на touch API 30,
  **45/45** на TV API 31, **45/45** на API 28 (состав: `MainActivityUiTest` 8,
  `Stage3ErrorUiInstrumentedTest` 6, `Stage3WebViewInstrumentedTest` 5,
  `SearchHistoryStoreInstrumentedTest` 4, `MirrorProbeInstrumentedTest` 3,
  `LibraryStoreInstrumentedTest` 8, `LegacyResumeImporterInstrumentedTest` 4,
  `DataPreservationInstrumentedTest` 2, `WebViewJsInstrumentedTest` 3,
  `SettingsStoreInstrumentedTest` 1, `ExampleInstrumentedTest` 1). На API 28 перед
  прогоном отключено системное подтверждение immersive-режима/скринсейвер, чтобы
  системный оверлей не перехватывал фокус Espresso.
- **T65 — обновление поверх Stage 2 (реальный AVD touch):** установлен базовый
  APK Stage 2; в гостевом WebView установлены синтетические тестовая cookie и
  localStorage (значения в evidence не выводятся); в data приложения положена
  настоящая SQLite-БД версии 1 (схема Stage 2, `user_version=1`) с 2 карточками,
  1 категорией, 1 избранным, 1 записью истории и 3 записями `meta`; записаны
  настройки Stage 2 (`seek_step=30`, `resume_rewind=5`, `subtitle_scale=125`,
  `mirror_mode=1`, `start_destination=home`, `last_mirror=https://hdrezka-home.tv`).
  Затем `adb install -r` финального APK: `Success`; `firstInstallTime` сохранён
  (`2026-12-29 23:26:05`), `lastUpdateTime` изменился (`23:26:05` → `23:26:57`).
  После запуска: WebView открыл `https://hdrezka-home.tv/`, тестовая cookie и
  localStorage сохранены; БД `user_version=2`, появилась таблица `search_history`
  и индекс `idx_search_history_used`; все прежние таблицы/ключи/счётчики/значения
  (`cards=2`, `favorites=1`, `favorite_categories=1`, `history=1`, `meta=3`)
  совпали с исходными; настройки сохранены; повторный старт безопасен (те же
  счётчики, дублей нет). Подробный обезличенный протокол —
  [STAGE-3-EVIDENCE/protocols/update-v1-to-v2.txt](STAGE-3-EVIDENCE/protocols/update-v1-to-v2.txt).

## 3. Изменения SPEC.md и README.md

`SPEC.md` обновлён первым (версия 0.6, этап 3) и после реализации сверен с
фактическим поведением. `README.md` дополнен пользовательскими инструкциями.
История плана и этап 2 в SPEC сохранены; добавлены FR-15–FR-17, этап 3 в §10 и
T65–T83 в §11.

| Документ / раздел | Что изменено | Новые FR / проверка |
|---|---|---|
| SPEC.md, версия/статус, цель, §4 | Зафиксирован этап 3: поиск/история, плотность, фильтры, проверка зеркал, ошибки; архитектура одного WebView/PlayerJS/SQLite/security | FR-15–FR-17, §10.3 |
| SPEC.md FR-2, FR-6 | Плотность только home/catalog; история поиска в нативном вводе, удаление/очистка, поведение клавиатуры на 800×454; реальные URL фильтров и сохранение параметров | T67–T70, T75–T79 |
| SPEC.md FR-8, FR-17 | Статусы и ограничения проверки зеркал, «требуется проверка в браузере», HEAD+GET, таймауты/редиректы/отмена, запрет изменения состояния; различение ошибок/пустой выдачи/проверочной страницы, сохранение цели и состояния | T72–T74, T81–T82 |
| SPEC.md FR-9, FR-10, FR-13 | Настройка «Карточек в ряду» 0/3–7 в `hdrezka_settings`, безопасное ограничение на узком экране; компактные прокручиваемые диалоги поиска/зеркал; личный поисковый запрос не в «Последней странице» | T65–T71, T75–T76 |
| SPEC.md FR-15 | Новое требование: история 20 уникальных запросов в `search_history` SQLite v2 (ключ/строка/время), нормализация/120 code points, сохранение только при явном запуске, UI выбора/удаления/очистки, безопасное восстановление URL и структурированных живых подсказок без HTML/innerHTML, пустая выдача | T65–T71 |
| SPEC.md FR-16 | Новое требование: плотность 3–7/«Как на сайте», CSS только home/catalog, сохранение карточки/фокуса/скролла, ограничение безопасным числом (5 на 800×454), fallback+диагностика; подтверждённые фильтры/пагинация и сброс, пустой результат | T75–T80 |
| SPEC.md FR-17 | Новое требование: офлайн/DNS/TLS/timeout/HTTP 403/404/5xx/проверочная страница/пустая выдача по контекстам, «Повторить»/«Назад»/«Зеркало», сохранение цели/query/фильтров/фокуса, запрет дублей и сохранения ошибки как последней страницы | T81–T82 |
| SPEC.md §10, §11, риски, решения 31–36, §14 | Добавлен этап 3 (`OPENCODE-STAGE-3.md`), матрица T65–T83, риски утечки запроса/ложного «доступно»/миграции/вёрстки, решения по хранению/проверке/плотности/маршрутам и шаг 9 плана touch-проверок | T65–T83 |
| README.md | Добавлены разделы «Поиск и история запросов», «Каталог: плотность и фильтры», «Проверка зеркал» (включая смысл «требуется проверка в браузере»), обновлены возможности, офлайн/ошибки, зеркала (403/проверочная не запускают автосмену), список настроек | сверено с интерфейсом и тестами |
| README.md (ограничения) | Явно указано, что сайт не сочетает `filter` с `best/<жанр>/<год>/` (максимум 2 параметра), пустая страница каталога приходит с HTTP 404, а 800×454 ограничивает выбор 6/7 пятью колонками | T76, T78 |

`android/app/src/main/assets/rules.json` не изменялся: SHA-256-пин удалённых
правил и механизм `RemoteRules` сохранены без изменений.

## 4. Архитектура изменений, миграция SQLite 1→2 и сохранность данных

### Файлы и назначение

- **`LibraryStore.kt`** — схема БД поднята с 1 до 2:
  - `createSchemaV1(db)` — прежние таблицы `cards`, `favorite_categories`,
    `favorites`, `history`, `meta` и индексы без изменений;
  - `createSchemaV2(db)` — новая таблица
    `search_history(id INTEGER PRIMARY KEY AUTOINCREMENT, query_key TEXT NOT NULL UNIQUE, query_text TEXT NOT NULL, used_at INTEGER NOT NULL)`
    и индекс `idx_search_history_used(used_at DESC, id DESC)`;
  - `onCreate` вызывает V1→V2; `onUpgrade` последовательно `if (oldVersion < 1) createSchemaV1; if (oldVersion < 2) createSchemaV2` внутри транзакции `SQLiteOpenHelper`; `onDowngrade` по-прежнему бросает исключение, автоматического удаления/пересоздания БД нет;
  - `KeepDatabaseErrorHandler` не удаляет файл при сообщении о повреждении (в отличие от стандартного обработчика Android), ошибка доходит до UI/повтора;
  - новые методы: `saveSearchQuery(raw, now)` (нормализация, удаление прежней строки и вставка с новым id, вытеснение старше 20), `listSearchHistory(limit)`, `deleteSearchQuery(queryKey)`, `clearSearchHistory()`, `countSearchHistory()`, `trimSearchHistory()`;
  - `onDestroy` в `MainActivity` теперь закрывает `libraryStore` (исправлена утечка соединения, проявлявшаяся на API 28).
- **`SearchHistoryRules.kt`** — чистые правила: trim/схлопывание пробелов, 120 Unicode code points без разрыва суррогатной пары, ключ в нижнем регистре `Locale.ROOT`, показ в исходном регистре; константы лимита 20.
- **`CatalogPolicy.kt`** — `CatalogDensity` (0/3–7, `MIN_CARD_WIDTH_DP=96`, боковые поля 40 dp, безопасный максимум по ширине в dp: 533 dp → 5, 960 dp → 7) и `CatalogFilters` (разбор подтверждённых маршрутов `/films|series|...`, `?filter=...`, `/page/N/`, `/best/<genre>/<year>/`, сводка активных фильтров, `resetUrl`, `buildUrl` с отклонением непроверенных значений и неподдерживаемого сочетания filter+best).
- **`PageErrorClassifier.kt`** — чистые перечисления/функции: контекст (`HOME/SEARCH/CATALOG/TITLE/OTHER`), WebView-коды (DNS/TLS/timeout/connect/offline), HTTP 403/404/5xx/other, проверочная страница по маркерам/Anubis/CAPTCHA, пустой текст выдачи; `isRetryableForAutoSwitch` исключает 403/проверочную/офлайн.
- **`MirrorProbe.kt`** — `ProbeTransport` (`UrlConnectionProbeTransport`: только HTTPS, `instanceFollowRedirects=false`, без cookies/авторизации, явная обработка gzip с лимитом тела 64 КБ, `HttpsURLConnection` без обхода сертификата), `MirrorProbe` (HEAD, один GET при 200/403/405/501, ручные редиректы ≤3 только HTTPS+allow-list, классификация 200 по телу/маркерам, замер latency, бюджеты 3,5/4/4,5 с), `MirrorProbeRunner`/`Session` (пул ≤3 потоков, общий дедлайн 9,5 с, отмена `cancel()` с `cancelActive`/interrupt/shutdown, защита координатора от исключений задач, синтетические timeout-результаты).
- **`UrlPolicy.kt`** — добавлены `isSearchPath`, `safeSearchRouteFromUrl` (только `do/subaction/q/page`), `resolveSearchRelative`, `sanitizeSearchQuery`, `readSearchQuery`, `safeMirrorRemap` (переносит только проверенные home/title/catalog/search пути и query; отклоняет служебные URL `login`, `index.php?do=...` и фрагменты; `q` поиска сохраняется); прежняя политика «Последней страницы» не пропускает поиск.
- **`MainActivity.kt`**:
  - новый компактный диалог поиска `dialog_search.xml`: поле ввода + «Отмена»/«Найти», подсказка, заголовок истории, «Очистить», прокручиваемый список строк с отдельной кнопкой «Удалить» (contentDescription содержит запрос), пустое состояние; загрузка/удаление/очистка через `libraryExecutor` с токенами поколений (запоздалые callback не возвращают удалённые строки); подтверждение очистки через `showConfirmDialog`; на touch при входе показывается история, клавиатура открывается касанием поля; на TV клавиатура вызывается сразу; состояние открытого диалога/черновика и ожидающего запроса сохраняется в `savedInstanceState`;
  - настройка плотности в меню настроек (`drawer_set_density`, `SettingsStore.catalogColumns`), немедленное применение через `__tvApplySettings`, Toast при ограничении, показ уведомления при входе на home/catalog;
  - новый диалог зеркал `dialog_mirrors.xml`: строки с «Главная: …»/«Страница: …», кнопки «Проверить»/«Закрыть», прогрессивное обновление, отмена сессии при закрытии/уничтожении, ручной выбор через `loadMirror` с `UrlPolicy.safeMirrorRemap`;
  - окно ошибки `error_view` (полноэкранный тёмный фон, текст по контексту, «Повторить»/«Назад»/«Выбрать зеркало») и окно пустой выдачи `empty_view` (сообщение с запросом/фильтрами, «Изменить запрос»/«Сбросить фильтры» и «Назад»); `verifyPageAfterLoad` повторно проверяет проверочную страницу (до ~5 с, не мешая штатному решению Anubis), распознаёт пустую выдачу; `verifyNotFoundAsEmpty` превращает 404-страницу пустого каталога/поиска сайта в пустую выдачу с фильтрами/сбросом; повтор открывает сохранённую цель без `about:blank`/`clearHistory`, сохраняя историю Back;
  - `isNetworkAvailable()` с обработкой отсутствия разрешения; `onSslError` не обходит сертификат;
  - новые константы состояния (`STATE_SEARCH_ROUTE`, `STATE_FAILED_TARGET`, `STATE_PENDING_SEARCH_QUERY`, `STATE_SEARCH_DIALOG_*`) — только в `savedInstanceState`, не в «Последней странице» и не в логах.
- **`SettingsStore.kt`** — `catalogColumns` (`catalog_columns` в `hdrezka_settings`, допустимые 0/3–7, иначе 0).
- **`WebViewConfigurator.kt`** — обработчик `onReceivedSslError` (cancel + ошибка TLS без обхода), подавление консольных сообщений страницы (`onConsoleMessage` возвращает `true`, чтобы URL с запросом не попадали в logcat), сохранена буферизация main-frame HTTP-ошибок.
- **`WebBridge.kt`** — новый тип сообщения `diagnostic` (безопасная диагностика несовпадения селекторов плотности, без query).
- **JS `tvkeys.js`** — плотность каталога (только home/catalog, grid CSS, якорь видимой карточки/фокуса/скролла, `data-cols`, самовосстановление style, `MutationObserver` + fallback `selector_miss`); безопасное восстановление живых подсказок поиска (sessionStorage v2: origin/path/q/ts + до 10 `{href,text}`, проверка same-origin http/https, `createElement`/`textContent`, без HTML/innerHTML, TTL 1 ч); `classifyPage()` для проверочной страницы/пустой выдачи; `__tvApplySettings` с `catalogColumns`/`catalogColumnsEffective`.
- **JS `uifilter.js`** — самовосстановление `__tv_filter_style`, если сайт на touch-шаблоне пересобирает `head` и удаляет style (иначе пропадали скрытие сайдбара/рекламы и масштаб страницы).
- **Ресурсы** — `dialog_search.xml`, `dialog_mirrors.xml`, изменения `activity_main.xml` (фон/компактность error_view, пустая выдача, строка плотности), строки статусов/ошибок/подсказок.
- **Тесты** — `SearchHistoryRulesTest`, `MirrorProbeTest`, дополнения `UrlPolicyTest`, `SearchHistoryStoreInstrumentedTest`, `Stage3WebViewInstrumentedTest`, `Stage3ErrorUiInstrumentedTest`, `MirrorProbeInstrumentedTest`, `SettingsStoreInstrumentedTest`, дополнения `MainActivityUiTest`.

### Миграция и сохранность

Последовательная миграция 1→2 только добавляет `search_history` и индекс в
транзакции; существующие таблицы/ключи/счётчики не переписываются. Проверено:
реальной v1-БД с данными (`cards`, `favorite_categories`, `favorites`, `history`,
`meta`) через `LibraryStore`; повторный запуск безопасен; схема чистой установки
совпадает с обновлённой (14 объектов `sqlite_master`, `user_version=2`); неполная
v1-БД с конфликтом имени даёт ошибку, файл остаётся, после ручного исправления
повторная миграция проходит с сохранением данных; повреждённый файл не удаляется
автоматически (кастомный error handler), ошибка воспроизводима; T65 live на AVD
подтвердил сохранность данных, настроек, тестовой cookie и localStorage.

## 5. Пользовательские сценарии и точные ограничения сайта

- **Поиск:** меню → «Поиск»; последние 20 уникальных запросов хранятся локально в
  `search_history` (не в истории просмотров); выбор строки одним нажатием/OK
  запускает поиск; отдельная кнопка «Удалить» у строки; «Очистить» — с
  подтверждением; запрос сохраняется только после явного «Найти»/выбора строки.
  На 800×454 при входе видна история, клавиатура открывается касанием поля (поле и
  кнопки остаются над ней); на TV клавиатура вызывается сразу. Кириллица, латиница
  и вставка передаются в форму сайта как точная строка (JSON-экранирование, без
  двойного URL-кодирования). Возврат из карточки сохраняет запрос/результаты/
  прокрутку/фокус; при пересоздании Activity сохраняются открытый диалог/черновик,
  безопасный маршрут поиска и ожидающий запрос в `savedInstanceState`. Личный запрос
  не пишется в логи, не хранится в «Последней странице» и не сохраняется как HTML.
  Пустая выдача показывает запрос и «Изменить запрос»/«Назад».
- **Каталог и плотность:** «Карточек в ряду» в настройках: «Как на сайте»/3/4/5/6/7;
  применяется только на главной и страницах каталога. На TV 1920×1080 все 3–7
  помещаются (7 колонок — по 125 CSS px, читаемые названия, без горизонтальной
  прокрутки). На 800×454 (≈533 dp) сайт сам использует 5 колонок (проверено:
  CSS-ширина макета 1000 при visual scale 0,534, карточки ~139 px физически); выбор
  6/7 заменяется на безопасные 5 с Toast «На этом экране доступно 5 карточек в
  ряду; выбор 7 сохранён для широкого экрана», исходный выбор хранится в настройках.
  При изменении селекторов остаётся штатная вёрстка, в лог идёт безопасная
  диагностика `selector_miss`.
- **Фильтры сайта (фактические ограничения):** доступны:
  - сортировка `?filter=last|popular|soon|watching` с пагинацией
    `/series/page/2/?filter=popular` (проверено live: «Популярные + Сериалы»,
    активная вкладка, 36 карточек, ссылка page/2);
  - «Лучшие» с жанром и годом в пути `/series/best/action/2024/` (и `/page/N/`),
    жанр — путь `/series/best/action/`, год — сегмент пути `2024`;
  - сайт **не сочетает** `filter` с `best/<жанр>/<год>/` (на странице best нет
    вкладок сортировки, query `filter` игнорируется) — поэтому одновременно
    доступны максимум два параметра: жанр+год или сортировка+страница; третий
    параметр не обещается и не поддерживается в `CatalogFilters.buildUrl`.
  - Сброс одного параметра выполняется штатными контролами сайта (выбор другого
    года/жанра/вкладки), полный сброс — «Сбросить фильтры»/базовый раздел
    `/series/` или `/films/`; пустая страница каталога приходит с HTTP 404 и
    текстом «Ничего не можем найти по данному запросу» — приложение показывает
    «Ничего не найдено по фильтрам: Сериалы · Лучшие · Боевики · 1910» с активными
    фильтрами и действиями «Сбросить фильтры»/«Назад». Статус «Завершён» и число
    серий берутся только со страницы сайта; собственной БД каталога нет.
  - Параметры/страница/прокрутка/фокус сохраняются при переходе в карточку и Back
    (live: `/series/?filter=popular`, scrollY=900, активная ссылка карточки
    восстановлены после Back; дублей нет).
- **Проверка зеркал:** «Проверить» в диалоге зеркал проверяет главную (и отдельно
  целевую страницу, если диалог открыт из поиска/каталога/карточки). Для текущего
  живого сайта все 5 зеркал требуют проверки в браузере:
  `hdrezka-home.tv`, `hdrezka.sh`, `hdrezka.website` отдают HTTP 200 с Anubis-
  проверочной страницей («Проверяем, что вы не бот!»); `hdrezka.ag` — 301→
  `hdrezka-home.tv` (конечный хост показан) с той же проверкой; `hdrezka.fi` —
  HTTP 200 страница входа без явных признаков рабочего сайта («нет явных признаков
  сайта»). Это не «доступно»: статус «требуется проверка в браузере» означает, что
  сервер ответил 200, но тело похоже на проверочную/капча-страницу или не содержит
  признаков сайта; открывать в браузере/WebView всё равно нужно, проверка сайта не
  обходится. Целевая страница поиска на `hdrezka-home.tv` при этом дала «доступно»
  (HTTP 200, 563 мс) — главная не доказывает доступность карточки/поиска, поэтому
  строки «Главная» и «Страница» раздельны.
- **Ошибки:** различаются офлайн (нет сети), DNS, TLS, timeout, connect, HTTP 403,
  404, 5xx, прочие 4xx, проверочная страница HTTP 200; текст содержит контекст
  («Главная»/«Поиск»/«Каталог»/«Карточка») и действия «Повторить»/«Назад»/«Выбрать
  зеркало». 403/проверочная страница не запускают автосмену; автосмена при
  стартовом DNS/timeout/connect/5xx остаётся ограниченной двумя попытками и
  выключена при входе. Повтор открывает сохранённую цель с query/фильтрами;
  офлайн-поиск сохраняет запрос и после восстановления сети/«Повторить» открывает
  выдачу без повторного ввода и без дублей истории; ошибка не становится
  «Последней страницей» и не удаляет локальные данные.

## 6. Матрица T65–T83 и регрессий

Обозначения: **auto** — автоматический тест (JVM/инструментальный), **live** —
реальный сайт/эмулятор, **stand** — локальный стенд/изолированная подмена
основного документа с пометкой «тестовый ответ», **partial** — частичная проверка.
TV = `Stage3C_TV_API31` (в первом прогоне `Stage3_TV_API31`), touch = `Stage3C_Touch_API30` (в первом прогоне `Stage3_Touch_API30`), API28 = `Stage3C_API28` (в первом прогоне `Stage3_API28`).

| ID | Ожидание | Фактический результат, метод/доказательство | TV | Touch | API28 |
|---|---|---|---|---|---|
| T65 | Обновление поверх Stage 2: схема 1→2, данные/настройки/cookies/meta сохранены, повтор безопасен | **live** (touch): `adb install -r` поверх Stage 2, `firstInstallTime` сохранён, БД v2, все данные/настройки/тестовая cookie/localStorage сохранены, повтор без дублей; **auto** `SearchHistoryStoreInstrumentedTest.upgradesRealV1DatabasePreservingAllDataAndMatchesFreshV2Schema`; протокол [update-v1-to-v2.txt](STAGE-3-EVIDENCE/protocols/update-v1-to-v2.txt) | auto | live + auto | auto |
| T66 | Чистая установка создаёт ту же схему 2; битая/неполная БД — ошибка и повтор без автоудаления | **live** (touch): `pm clear` + запуск → `user_version=2`, схема совпала с обновлённой; **auto** `failedMigrationKeepsDatabaseFileAndRetryWorksAfterRepair`, `corruptDatabaseReportsErrorWithoutAutomaticDeletion`; протокол [fresh-v2.txt](STAGE-3-EVIDENCE/protocols/fresh-v2.txt) | auto | live + auto | auto |
| T67 | «матрица», Matrix, составной русский запрос, вставка; точная передача без двойного кодирования | **auto** `Stage3WebViewInstrumentedTest.tvSearchTransmitsExactUnicodeWithoutDoubleEncoding` (точное значение, `q=` один раз, кириллица URL-кодируется один раз, `&`/кавычки/ёж); **live** поиск «Matrix» → URL `.../search/?do=search&subaction=search&q=Matrix` и выдача; скриншот [touch-search-results.png](STAGE-3-EVIDENCE/screenshots/touch-search-results.png); **partial**: вставка идёт через штатный `EditText` (собственная раскладка не внедрялась), отдельный автотест/живой прогон вставки из буфера не выполнялся | auto (вставка partial) | auto + live (вставка partial) | auto (вставка partial) |
| T68 | 21 запрос, повтор старого, регистр/пробелы → 20 уникальных в правильном порядке | **auto** `SearchHistoryStoreInstrumentedTest.searchHistoryNormalizesTrimsTo20DeletesAndClearsSeparately`, `SearchHistoryRulesTest` (нормализация/120 code points/суррогаты) | auto | auto | auto |
| T69 | Выбрать старый запрос, удалить строку, отменить/подтвердить очистку; история просмотров/избранное не меняются | **auto** `MainActivityUiTest.searchDialogShowsHistoryDeletesClearConfirmAndKeepsLibrary`, `selectingHistoryRowStartsSearchOnceAndMovesQueryToTop`; **live** диалог с историей/удалением/очисткой: [touch-search-history.png](STAGE-3-EVIDENCE/screenshots/touch-search-history.png) | auto | auto + live | auto |
| T70 | Поиск → карточка → Back: запрос, результаты, скролл, фокус восстановлены | **live touch API 30 (полный сценарий, финальный APK 73875894...):** поиск «Matrix» → 9 результатов, карточка №6 при scrollY=382 в фокусе → карточка → аппаратный Back → URL поиска, поле «Matrix», 9 результатов, scrollY=382, `activeElement` — исходная ссылка карточки, видима; протокол [closure-t70.txt](STAGE-3-EVIDENCE/protocols/closure-t70.txt), снимки [closure-t70-results.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t70-results.png), [closure-t70-back.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t70-back.png). Профили: touch API 30 — полный live + инстр./JVM; TV API 31 и API 28 — полный live **не выполнялся**, только отдельные инстр. тесты (структурированное восстановление подсказок, черновик диалога и ожидающий запрос после recreate) + JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`; восстановление scroll/focus на Back — только анализ кода (подробно в §6.1) | полный live: нет; отд. инстр. + JVM/код (§6.1) | полный live + инстр./JVM | полный live: нет; отд. инстр. + JVM/код (§6.1) |
| T71 | Ошибка поиска/офлайн/пересоздание Activity: запрос и безопасный маршрут сохранены, запрос не в «Последней странице»/логах | **auto** `Stage3ErrorUiInstrumentedTest.pendingSearchQuerySurvivesActivityRecreate`, `MainActivityUiTest.searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery`, `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute` (маршрут поиска отклоняется safeRouteFromUrl), `Stage3WebViewInstrumentedTest/searchHints...`; **live** (touch): офлайн-поиск «Matrix» → ошибка → восстановление сети → «Повторить» открыл выдачу `...q=Matrix`, запрос сохранён один раз; **live** в logcat процесса нет текста запроса (консоль WebView подавлена); скриншоты [touch-error-offline.png](STAGE-3-EVIDENCE/screenshots/touch-error-offline.png), [touch-search-empty.png](STAGE-3-EVIDENCE/screenshots/touch-search-empty.png) | auto + live | auto + live | auto |
| T72 | Проверить пять зеркал: результаты ≤10 с, UI отвечает, закрытие отменяет, страница не меняется | **live** (TV): все 5 результатов с задержками 533/1063/854/615/585 мс, состояние «проверяется…» видно, диалог/страница не изменились; закрытие сразу после старта — приложение живо, lastMirror не изменён; **auto** `MirrorProbeTest.runnerBoundsParallelismReturnsWithinBudgetAndCancelsSilently`, `runnerSynthesizesTimeoutForStuckTransportWithinPackageBudget`, `MirrorProbeInstrumentedTest.runnerCancelStopsCallbacksWithinBudget`; скриншоты [tv-mirror-checking.png](STAGE-3-EVIDENCE/screenshots/tv-mirror-checking.png), [tv-mirror-results.png](STAGE-3-EVIDENCE/screenshots/tv-mirror-results.png); протокол [mirror-live.txt](STAGE-3-EVIDENCE/protocols/mirror-live.txt) | live + auto | live + auto | auto |
| T73 | Стенд: 200 рабочая/проверочная, 403, 5xx, timeout, недоверенный редирект; статусы/код/хост различаются | **stand/auto** `MirrorProbeTest.classifiesWorkingChallenge4034045xxAndUncertain`, `head403FallsBackToSingleGet`, `redirectsOnlyToAllowedHttpsHostsUpToThreeHops`, `timeoutOfflineInvalidAndTlsAreDistinct`, `onlineProviderFailureDoesNotCrashProbeOrRunner`; `MirrorProbeInstrumentedTest.standResponsesClassifyCorrectlyAndRedirectStaysOnAllowedHost`, `probeTimesOutAndProductionTransportRejectsNonHttps`; **live** те же статусы на 5 зеркалах (проверочная/вход без признаков) | auto | auto | auto |
| T74 | Ручной выбор зеркала из карточки/поиска сохраняет допустимый путь/query; при сессии предупреждение; автосмены от «Проверить» нет | **live touch API 30 (финальный APK, синтетическая тестовая сессия, без реального аккаунта):** «Проверить» не сменило страницу/зеркало и не показало предупреждение; ручной выбор hdrezka.fi при тестовой сессии показал предупреждение «Сменить зеркало? Вход привязан к домену…», приложение перенесло допустимые path/query: URL WebView стал `https://hdrezka.fi/search/?do=search&subaction=search&q=Matrix` и `https://hdrezka.fi/films/fiction/981-matrica-1999-latest.html`. **Ограничение результата (не дефект переноса адреса):** выбранное зеркало hdrezka.fi ответило **HTTP 404** на поиск — снимок [closure-t74-search-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-search-mirror-result.png) показывает экран ошибки «Поиск. Страница не найдена (HTTP 404)…», а не результаты; снимок карточки [closure-t74-card-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-mirror-result.png) показывает пустую страницу без содержимого — успешная загрузка выдачи/карточки на hdrezka.fi **не подтверждена**. Снимки: [closure-t74-dialog-before.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-dialog-before.png), [closure-t74-dialog-probed.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-dialog-probed.png), [closure-t74-warning.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-warning.png), [closure-t74-card-dialog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-dialog.png), [closure-t74-card-warning.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-warning.png), [closure-t74-search-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-search-mirror-result.png), [closure-t74-card-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-mirror-result.png); протокол [closure-t74.txt](STAGE-3-EVIDENCE/protocols/closure-t74.txt). Профили: touch API 30 — описанный live + инстр./JVM; TV API 31 и API 28 — полный live **не выполнялся** (ручной выбор с сессией/предупреждением и переносом на TV/API28 не проверялся; live-проверка зеркал T72/T73 на TV — отдельная диагностика), только отдельные инстр. (`MainActivityUiTest.mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror`, стенд `MirrorProbeInstrumentedTest`) + JVM (`UrlPolicyTest.manualMirrorRemap...`, `MirrorManagerTest`, `MirrorProbeTest`); предупреждение при сессии — live touch + анализ кода (подробно в §6.1) | полный live: нет; отд. инстр. + JVM/код (§6.1) | live (перенос/предупреждение; зеркало ответило 404/пустой страницей) + инстр./JVM | полный live: нет; отд. инстр. + JVM/код (§6.1) |
| T75 | «Как на сайте» и 3–7 на TV: сразу, сохраняется после перезапуска | **live** (TV): 7 колонок, grid 7, `scrollWidth=innerWidth`, читаемые названия; **auto** `MainActivityUiTest.settingsDensityRowCyclesPersistsAndStartsAsSite`, `SettingsStoreInstrumentedTest.catalogDensityDefaultsPersistsAndSanitizes`, `Stage3WebViewInstrumentedTest.densityAppliesOnlyToHomeAndCatalogAndPreservesFocusWithFallback`; скриншот [tv-home-density-7.png](STAGE-3-EVIDENCE/screenshots/tv-home-density-7.png) | live + auto | auto | auto |
| T76 | 800×454 и длинные названия: кликабельность, без перекрытий/горизонтальной прокрутки, небезопасное число → ближайшее безопасное + сообщение, выбор сохранён | **live** (touch): выбор 7 → Toast «…доступно 5… выбор 7 сохранён…», фактические 5 колонок, `scrollWidth=innerWidth`, читаемые 2-строчные названия; **auto** `SearchHistoryRulesTest.separateRulesForCatalogDensityAndFilterRoutes` (533 dp → max 5, 6/7 → 5; 960 dp → 3–7), `Stage3WebViewInstrumentedTest.density...` (3→5, фокус/якорь, длинные названия); скриншоты [touch-density-clamped-toast.png](STAGE-3-EVIDENCE/screenshots/touch-density-clamped-toast.png), [touch-density-effective-5.png](STAGE-3-EVIDENCE/screenshots/touch-density-effective-5.png) | auto | live + auto | auto |
| T77 | Изменение DOM/нет селекторов: штатная вёрстка, фокус/переход работают, диагностика без падения | **auto** `Stage3WebViewInstrumentedTest.densityAppliesOnlyToHomeAndCatalogAndPreservesFocusWithFallback` (изменённый DOM → нет `__tv_density_style`, сообщение `diagnostic`/`selector_miss`, карусель не затронута, поиск/карточка исключены); **live** тач-шаблон удаляет head-style — самовосстановление `uifilter` проверено визуально/повторными запусками | auto | auto + live | auto |
| T78 | «Популярные + Сериалы», доступное двухпараметровое сочетание, сброс одного параметра отдельно от полного, пустой результат | **live touch API 30 (полный сценарий, финальный APK):** `/series/?filter=popular` (активная вкладка, 36 карточек, page/2) и вкладка «Последние поступления» → `/series/?filter=last` (отдельной кнопки очистки sort у сайта нет); `/series/best/action/2024/` (жанр+год) → штатная форма «Найти лучшие»: сброс года → `/series/best/action/` (жанр сохранён), сброс жанра → `/series/best/2024/` (год сохранён), полный сброс → `/series/best/`; пустая `/series/best/action/1910/` → «Ничего не найдено по фильтрам: Сериалы · Лучшие · Боевики · 1910», «Сбросить фильтры» → `/series/` (переход сброса подтверждён в предыдущем живом прогоне этапа 3, в closure зафиксирован экран пустой выдачи); протокол [closure-t78.txt](STAGE-3-EVIDENCE/protocols/closure-t78.txt), снимки [closure-t78-two-params.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-two-params.png), [closure-t78-year-reset.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-year-reset.png), [closure-t78-genre-reset-final.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-genre-reset-final.png), [closure-t78-full-reset.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-full-reset.png), [closure-t78-empty-catalog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-empty-catalog.png), [closure-t78-popular-series.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-popular-series.png). Ограничение сайта: одновременно максимум 2 параметра (filter+best не сочетаются), SPEC FR-16/T78 обновлены. Профили: touch API 30 — полный live + инстр./JVM; TV API 31 — полный live **не выполнялся** (ранее на TV отдельно зафиксирован только live-экран пустого каталога с фильтрами [tv-catalog-empty-filters.png](STAGE-3-EVIDENCE/screenshots/tv-catalog-empty-filters.png), не полный T78); API 28 — полный live **не выполнялся**; на TV/API28 — отдельные инстр. тесты (`classifyPage...`, `lateCardsAndLateEmptyResult...`, `foreverLoadingSearchAndCatalog...`) + JVM (`SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset`, `UrlPolicyTest.manualMirrorRemap...`); отдельный сброс года/жанра через форму сайта — live touch, на TV/API28 только анализ кода/сайта (подробно в §6.1) | полный live: нет; отд. live пустой экран + инстр./JVM/код (§6.1) | полный live + инстр./JVM | полный live: нет; отд. инстр. + JVM/код (§6.1) |
| T79 | Пагинация, карточка, Back, повтор: параметры, страница, карточка и фокус сохранены без дублей | **live** (touch): `/series/?filter=popular` → scroll 900 → карточка → hardware/native Back → URL `...?filter=popular`, scrollY=900, активная ссылка карточки, 36 карточек; **auto/код** tvkeys `saveState/restoreState`, `PageErrorClassifier`/retry без `about:blank`/`clearHistory` | auto | live + auto | auto |
| T80 | Поиск/каталог → Play ≤ 2 касания; отдельно «Продолжить», трейлер, закладка; недоступный перевод и Back без ловушки | **live touch API 30 (финальный APK):** Play — 2 касания (карточка → центр Play), видео реально играло (`paused=false`, `readyState=4`, 2.15 с→33 с); «Продолжить» — 2 касания из меню, после просмотра 54 с открылась карточка с `paused=false`, `currentTime=50.42 с` (откат 3 с); трейлер — карточка + «Смотреть трейлер» открыл встроенное окно, X безопасно вернул на карточку; закладка — 2 касания от поиска: добавление при `paused=true` не запустило видео, нажатие звезды во время воспроизведения не изменило `paused=false` и не перехватило плеер. Протокол [closure-t80.txt](STAGE-3-EVIDENCE/protocols/closure-t80.txt), снимки [closure-t80-play-two-taps.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-play-two-taps.png), [closure-t80-favorite.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-favorite.png), [closure-t80-continue-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-continue-result.png), [closure-t80-trailer.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-trailer.png). **Недоступный перевод — частично:** на доступных гостевых тайтлах все проверенные переводы переключались без ошибки; live-контент с недоступным переводом без входа/Premium не найден. Сообщение сайта («Перевод … доступен только для Premium») и безопасный Back проверены **стендовой симуляцией** штатного обработчика сайта ([closure-t80-premium-stand.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-premium-stand.png)), не live-ответом. Альтернативный путь «Продолжить» через экран истории (3 касания) отдельно не замерялся. Профили: TV API 31 и API 28 — полный live **не выполнялся**; там пройдены только отдельные инструментальные/JVM-тесты JS карточки/возобновления и библиотеки/избранного, не покрывающие трейлер/недоступный перевод/счёт касаний live | полный live: нет; отд. инстр./JVM (не полный T80) | live (Play/Продолжить/трейлер/закладка) + стенд по переводу + partial | полный live: нет; отд. инстр./JVM (не полный T80) |
| T81 | Главная/поиск/каталог/карточка: офлайн, DNS/timeout, 403/404/5xx, проверочная страница; текст/повтор/Back/зеркало | **live** (touch/TV): офлайн-главная, HTTP 404 карточки и пустой каталог, проверочная страница не ломает загрузку/распознаётся; **stand/auto** `Stage3ErrorUiInstrumentedTest.httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons`, `syntheticChallengePageIsNotTreatedAsSuccess`, `PageErrorClassifierTest`-часть `SearchHistoryRulesTest` (DNS/TLS/timeout/403/404/5xx/offline/challenge/empty), `Stage3WebViewInstrumentedTest.classifyPage...`; скриншоты [touch-error-404.png](STAGE-3-EVIDENCE/screenshots/touch-error-404.png), [touch-error-offline.png](STAGE-3-EVIDENCE/screenshots/touch-error-offline.png) | live + auto | live + auto | auto |
| T82 | Восстановление сети и повтор: открывается неудавшаяся цель, запрос/фильтры/фокус сохранены, без дублей | **live touch API 30 (полный сценарий, финальный APK):** каталог `/series/page/2/?filter=popular` (страница 2, «Популярные», 36 карточек, scrollY=167.33, фокус на карточке, history.length=22) → сеть выключена → клик по карточке → ошибка «Карточка. Нет подключения…» с «Повторить»/«Назад»/«Выбрать зеркало» → сеть включена → «Повторить» открыл именно неудавшуюся карточку `.../series/realtv/56029-bolshoy-pobeg-2023.html` → Back вернул `/series/page/2/?filter=popular` с 36 карточками, активным фильтром «Популярные», scrollY=167.33, исходным фокусом на карточке, history.length=23 (один переход, без about:blank/дублей); ещё один Back ушёл на предыдущую страницу, не дубликат каталога. Протокол [closure-t82.txt](STAGE-3-EVIDENCE/protocols/closure-t82.txt), снимки [closure-t82-offline-error.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-offline-error.png), [closure-t82-retry-title.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-retry-title.png), [closure-t82-back-catalog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-back-catalog.png). Ранее проверенный live-поиск «Matrix» после офлайн-ошибки и «Повторить» также открыл `/search/?...q=Matrix` без повторного ввода (touch). Профили: touch API 30 — полный live + инстр./JVM; TV API 31 и API 28 — полный live **не выполнялся**; там пройдены отдельные инстр. тесты (`httpErrorsAndTimeout...` — тексты/кнопки и Retry цели поиска с query; `foreverLoadingSearchAndCatalog...` — сохранение query/фильтров/страницы и Retry точной цели; `pendingSearchQuerySurvivesActivityRecreate`; `syntheticChallengePageIsNotTreatedAsSuccess`) + JVM (`UrlPolicyTest.searchRoutesKeepQuery...`, `SearchHistoryRulesTest.classifiesErrors...`); сохранение прокрутки/фокуса и отсутствие дублей истории при Back на TV/API28 — только анализ кода (подробно в §6.1) | полный live: нет; отд. инстр. + JVM/код (§6.1) | полный live + инстр./JVM | полный live: нет; отд. инстр. + JVM/код (§6.1) |
| T83 | Регрессия этапа 2: избранное, категории, продолжение, стартовый раздел, кэш, пульт/тач на обоих профилях | **auto** все 21 тест Stage 2 в составе 45/45 на touch/TV/API28 финальной сборки 73875894... (`LibraryStoreInstrumentedTest`, `LegacyResumeImporterInstrumentedTest`, `DataPreservationInstrumentedTest`, `WebViewJsInstrumentedTest`, `MainActivityUiTest` favorites/history, `ExampleInstrumentedTest`); **live** TV/touch ключевые экраны (главная, поиск, каталог, карточка/плеер, настройки/зеркала/ошибки). Открытые T53/T55/T58/T61/T62 этапа 2 не объявляются пройденными (MediaCodec/реальный fullscreen/реальные 403-5xx/поворот — partial/open как в Stage 2) | auto + live (базовые) | auto + live (базовые) | auto |

### 6.1. Точное покрытие T70/T74/T78/T82 по профилям

Полные живые сценарии T70/T74/T78/T82 выполнены **только на touch API 30**
(`Stage3C_Touch_API30`, протоколы `closure-t70.txt`, `closure-t74.txt`,
`closure-t78.txt`, `closure-t82.txt`). На TV API 31 (`Stage3C_TV_API31`) и
API 28 (`Stage3C_API28`) полные сценарии **не выполнялись** и не считаются
пройденными; ниже перечислено, что именно проверено отдельными тестами.

**T70 (поиск → карточка → Back).**
- **Touch API 30:** полный live — см. `closure-t70.txt` (запрос, 9 результатов,
  scrollY=382, фокус на исходной карточке после Back). Дополнительно на профиле
  пройдены инструментальные `Stage3WebViewInstrumentedTest.searchHintsRestoreIsStructuredSafeAndDoesNotStoreHtml`,
  `MainActivityUiTest.searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery`,
  `Stage3ErrorUiInstrumentedTest.pendingSearchQuerySurvivesActivityRecreate` и JVM
  `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`.
- **TV API 31:** полный live **не выполнялся**. Инструментальные тесты (отдельные
  действия): `searchHintsRestoreIsStructuredSafeAndDoesNotStoreHtml` (безопасное
  структурированное восстановление живых подсказок), `searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery`
  (черновик диалога после recreate, ввод не сохраняет запрос),
  `pendingSearchQuerySurvivesActivityRecreate` (ожидающий запрос после recreate).
  JVM: `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute` (query поиска
  сохраняется, маршрут не становится «Последней страницей»). Только анализ кода:
  восстановление прокрутки и фокуса результатов на Back (`tvkeys.js saveState/restoreState`,
  `MainActivity`) — отдельного инструментального/живого теста этого полного
  сценария на TV нет.
- **API 28:** полный live **не выполнялся**. Те же отдельные инструментальные
  тесты профиля и JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`;
  восстановление прокрутки/фокуса результатов на Back — только анализ кода.

**T74 (ручной выбор зеркала; предупреждение; «Проверить»).**
- **Touch API 30:** live с ограничением — при тестовой сессии «Проверить» не
  сменило URL/зеркало и не показало предупреждение; ручной выбор hdrezka.fi
  показал предупреждение и перенёс допустимые path/query в URL WebView
  (`/search/?do=search&subaction=search&q=Matrix`,
  `/films/fiction/981-matrica-1999-latest.html`); при этом зеркало hdrezka.fi
  ответило HTTP 404 на поиск (показан экран ошибки, не результаты), а снимок
  карточки пустой и не подтверждает загрузку содержимого — внешняя недоступность
  страницы, не дефект переноса. Инструментальные тесты профиля:
  `MainActivityUiTest.mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror`,
  `MirrorProbeInstrumentedTest` (3 теста стенда проверки/редиректов/таймаута/
  не-HTTPS/отмены). JVM: `UrlPolicyTest.manualMirrorRemapPreservesSafePathAndQueryAndRejectsServiceUrls`,
  `MirrorManagerTest` (автосмена ≤2, выключена при входе/ask/после успеха),
  `MirrorProbeTest`. Предупреждение при активной сессии проверено live touch и
  анализом кода (`MainActivity.isLoggedIn`/`confirmMirrorSwitch`).
- **TV API 31:** полный live **не выполнялся** (ручной выбор с тестовой сессией,
  предупреждением и переносом пути/query на TV не проверялся; live-диагностика
  зеркал T72/T73 — отдельная функция). Инструментальные тесты (отдельные
  действия): `mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror` и
  `MirrorProbeInstrumentedTest`. JVM: `UrlPolicyTest.manualMirrorRemap...`,
  `MirrorManagerTest`, `MirrorProbeTest`. Только анализ кода: предупреждение при
  активной сессии и UI-поток ручного выбора (`confirmMirrorSwitch`), без live/инстр.
  подтверждения на TV.
- **API 28:** полный live **не выполнялся**. Те же отдельные инструментальные
  тесты и JVM; предупреждение/ручной выбор UI — только анализ кода (как на TV).

**T78 (фильтры, сброс одного параметра отдельно, пустой результат).**
- **Touch API 30:** полный live — см. `closure-t78.txt`: `/series/?filter=popular`
  (36 карточек, page/2), вкладка → `/series/?filter=last`;
  `/series/best/action/2024/` → сброс года `/series/best/action/`, сброс жанра
  `/series/best/2024/`, полный сброс `/series/best/`; пустая
  `/series/best/action/1910/` с фильтрами; переход «Сбросить фильтры» → `/series/`
  подтверждён в предыдущем живом прогоне этапа 3 (в closure снят экран пустой
  выдачи). Инструментальные тесты профиля:
  `Stage3WebViewInstrumentedTest.classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages`,
  `classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`,
  `Stage3ErrorUiInstrumentedTest.lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`,
  `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`. JVM:
  `SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset` (разбор/сборка
  маршрутов, отклонение filter+best, resetUrl → `/series/`),
  `UrlPolicyTest.manualMirrorRemap...` (каталог с page/filter). Отдельный сброс
  года/жанра через штатную форму сайта подтверждён live touch.
- **TV API 31:** полный live **не выполнялся**; ранее в этапе 3 на TV отдельно
  зафиксирован только live-экран пустого каталога с фильтрами
  (`screenshots/tv-catalog-empty-filters.png`), что не равно полному T78.
  Инструментальные тесты (отдельные действия):
  `classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages`,
  `classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`,
  `lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError` (синтетический
  каталог → `empty_view` с «Сериалы · 2024»),
  `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget` (сохранение
  фильтров/страницы и Retry на `/series/best/action/2024/page/2/`). JVM:
  `SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset`,
  `UrlPolicyTest.manualMirrorRemap...`. Только анализ кода/сайта: сброс одного
  параметра через штатную форму «Найти лучшие» на TV не проверялся live; сохранение
  фильтров/прокрутки/фокуса при Back — анализ `tvkeys.js`/`MainActivity`.
- **API 28:** полный live **не выполнялся**. Те же отдельные инструментальные
  тесты и JVM; сброс одного параметра через форму сайта и Back-сохранение
  фильтров/фокуса — только анализ кода/сайта и live touch, не auto на API 28.

**T82 (ошибка сети на каталоге с фильтрами → «Повторить» → Back).**
- **Touch API 30:** полный live — см. `closure-t82.txt` (каталог
  `/series/page/2/?filter=popular`, 36 карточек, scrollY=167.33, фокус на
  карточке, history.length=22 → офлайн → ошибка на карточке → сеть → «Повторить»
  открыл точную карточку → Back восстановил страницу/фильтр/scrollY=167.33/фокус,
  history.length=23 без дублей; ещё один Back — предыдущая страница, не дубликат).
  Инструментальные тесты профиля:
  `Stage3ErrorUiInstrumentedTest.httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons`,
  `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`,
  `pendingSearchQuerySurvivesActivityRecreate`,
  `syntheticChallengePageIsNotTreatedAsSuccess`. JVM:
  `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`,
  `SearchHistoryRulesTest.classifiesErrorsContextsAndChallengePages`.
- **TV API 31:** полный live **не выполнялся**. Инструментальные тесты (отдельные
  действия): `httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons`
  (синтетические 403/503/404/timeout/TLS/DNS, тексты/кнопки, Retry цели поиска с
  `q=test`), `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`
  (сохранение `failedTargetUrl`/`currentPageUrl` с query и каталогом
  `/series/best/action/2024/page/2/`, Retry точной цели, отсутствие автосмены),
  `pendingSearchQuerySurvivesActivityRecreate`,
  `syntheticChallengePageIsNotTreatedAsSuccess`. JVM:
  `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`,
  `SearchHistoryRulesTest.classifiesErrorsContextsAndChallengePages`. Только анализ
  кода: восстановление фильтров/страницы/прокрутки/фокуса и отсутствие дублей
  истории при Back (`MainActivity`/`tvkeys.js`) — отдельного инструментального/
  живого теста полного Back-сценария на TV нет.
- **API 28:** полный live **не выполнялся**. Те же отдельные инструментальные
  тесты и JVM; Back-восстановление прокрутки/фокуса и отсутствие дублей — только
  анализ кода.

## 7. Замеры проверки пяти зеркал, тестовый стенд и отмена

**Живой сайт (TV, 5 зеркал, кнопка «Проверить»):**

| Зеркало | Статус | HTTP | Задержка | Конечный хост |
|---|---|---|---|---|
| hdrezka-home.tv (текущее) | требуется проверка в браузере · проверочная страница | 200 | 533 мс | hdrezka-home.tv |
| hdrezka.ag | требуется проверка в браузере · проверочная страница | 200 | 1063 мс | → hdrezka-home.tv (редирект 301) |
| hdrezka.fi | требуется проверка в браузере · нет явных признаков сайта | 200 | 854 мс | hdrezka.fi |
| hdrezka.sh | требуется проверка в браузере · проверочная страница | 200 | 615 мс | hdrezka.sh |
| hdrezka.website | требуется проверка в браузере · проверочная страница | 200 | 585 мс | hdrezka.website |

Пакетное завершение по опросу UI-дерева (`uiautomator dump` с накладными
расходами дампа) — **3,48 с**; худшая отдельная задержка — **1063 мс**; лимит
пакета в коде — 9,5 с, пул — 3 потока; JVM-тест с зависшим транспортом
подтверждает синтетические TIMEOUT-результаты и завершение в пределах бюджета
(тест `runnerSynthesizesTimeoutForStuckTransportWithinPackageBudget`: 5 запросов,
packageBudget=400 мс, завершение < 1500 мс с учётом накладных расходов JVM-теста).
Кнопка «Проверить» после завершения снова активна, диалог остаётся открытым,
активное зеркало/страница не меняются.

**Целевая страница (touch, диалог открыт из результатов поиска):** главная
`hdrezka-home.tv` — «требуется проверка в браузере · проверочная страница · HTTP 200 ·
416 мс»; страница поиска — «доступно · HTTP 200 · 563 мс · hdrezka-home.tv».
До проверки обе строки — «не проверено»; после — раздельные статусы.

**Тестовый стенд (локальный HTTP-сервер + тестовый транспорт; production TLS/
allow-list не отключаются):**
- 200 рабочая страница с маркерами (`#top-head`, `.b-content`) → `AVAILABLE`,
  HTTP 200, конечный хост;
- 200 проверочная страница Anubis/«Проверяем, что вы не бот» → `BROWSER_CHECK`,
  reason `CHALLENGE`, HTTP 200 (не «доступно»);
- 200 страница входа без признаков сайта → `BROWSER_CHECK`, reason `UNCERTAIN`;
- HEAD 403 → fallback один GET (реальный сайт так и отвечает на HEAD): рабочая
  страница → `AVAILABLE`, иначе HTTP 403; HEAD 405/501 также даёт один GET;
- 404 → HTTP 404 `UNAVAILABLE`; 503/5xx → HTTP 5xx `UNAVAILABLE`;
- timeout (read timeout 150–500 мс, /slow 900–1600 мс) → `UNAVAILABLE`/`TIMEOUT`
  без зависания; TLS `SSLHandshakeException` → reason `TLS` (сертификат не
  обходится); production-транспорт отклоняет `http://`; offline-провайдер →
  `OFFLINE` без сетевых запросов;
- редирект 302 на разрешённый `https://b.example/ok` → конечный хост `b.example`,
  статус по цели; редирект на `https://evil.example/...` или `http://...` →
  `UNAVAILABLE`/`REDIRECT_BLOCKED`, конечный хост `evil.example` показан, запрос на
  `evil.example` не выполнялся; цикл → `UNAVAILABLE`/`TOO_MANY_REDIRECTS` (лимит 3);
- параллелизм: 5 запросов, `maxParallel=3`, фактический максимум одновременно
  обрабатываемых запросов ≤3; отмена: после `Session.cancel()` колбэки не
  вызываются, `onComplete` не вызывается, транспорт получает `cancelActive`;
- защита от исключений: `online`, `Callable` и координатор перехватывают ошибки
  (найденный дефект с отсутствующим `ACCESS_NETWORK_STATE` больше не роняет
  приложение; есть регрессионный тест `onlineProviderFailureDoesNotCrashProbeOrRunner`).

**Отмена в живом UI:** после нажатия «Проверить» диалог закрыт через ~0,15 с;
приложение осталось живо (`pidof`), диалог закрыт, `lastMirror` не изменён,
сессия отменена; фоновых исключений в logcat нет.

## 8. Найденные и исправленные дефекты, риски, решения и проверки на устройстве

### Найденные и исправленные дефекты

1. **Отсутствовало разрешение `ACCESS_NETWORK_STATE`** — `ConnectivityManager`
   бросал `SecurityException` в потоке проверки зеркал, координатор падал с
   `ExecutionException` и приложение закрывалось. Исправлено: разрешение добавлено
   в манифест (нормальное, без запроса), `isNetworkAvailable()` и `online`-провайдер
   безопасно обрабатывают исключения, задачи/координатор перехватывают ошибки;
   добавлены тесты.
2. **Touch-шаблон сайта удалял внедрённый `style` фильтра** (`__tv_filter_style`):
   пропадали скрытие сайдбара/рекламы и масштаб страницы. Исправлено
   самовосстановлением `ensureStyle()` в `uifilter.js` (проверка раз в 800 мс и
   восстановление класса `tv-filter-on`); плотность так же восстанавливает свой
   style в `validateDensity()`.
3. **Пустой каталог сайта приходит с HTTP 404** («Ничего не можем найти по данному
   запросу») и показывался как общий сбой. Исправлено: `verifyNotFoundAsEmpty()`
   после `onPageFinished` проверяет классификатор для 404 в контексте каталога/
   поиска и переводит в пустую выдачу с активными фильтрами и «Сбросить фильтры»;
   404 карточки остаётся ошибкой HTTP 404.
4. **HEAD на живом сайте возвращает 403, а GET — 200 с проверочной страницей**:
   простое «403 → недоступно» было бы неверным. Исправлено: один ограниченный GET
   при HEAD 403/405/501 и при HEAD 200 для проверки тела; 403/капча/HTTP 200 без
   признаков сайта не считаются «доступно».
5. **Экран ошибки был нечитаем на светлой странице сайта** (белый текст без фона),
   не было кнопки «Назад», а повтор использовал `about:blank` + `clearHistory()`.
   Исправлено: полноэкранный тёмный фон, компактные кнопки «Повторить»/«Назад»/
   «Выбрать зеркало», прямой `loadUrl` цели с сохранением истории Back.
6. **Стандартный `SQLiteOpenHelper` удалял повреждённую БД** (системный
   `DefaultDatabaseErrorHandler`). Исправлено: передан `KeepDatabaseErrorHandler`,
   файл сохраняется для диагностики/повтора; тесты на неполную и повреждённую БД.
7. **Не закрывалось SQLite-соединение `libraryStore` в `onDestroy`** — на API 28
   проявлялось как `SQLITE_IOERR_SHORT_READ` при повторных Activity-тестах.
   Исправлено закрытием в `onDestroy`; после этого 42/42 на API 28.
8. **Живые подсказки поиска сохранялись как HTML и возвращались через
   `innerHTML`**, а консоль WebView могла писать URL с запросом в logcat.
   Исправлено: структурированное хранение `{href,text}` с проверкой origin/срока и
   сборкой через `createElement`/`textContent`; `WebChromeClient.onConsoleMessage`
   подавляет консоль страницы; запрос не логируется и не входит в «Последнюю
   страницу»; ожидающий запрос сохраняется в `savedInstanceState`.
9. **На 800×454 клавиатура закрывала историю поиска** — диалог показывал поле и
   историю одновременно с авто-показом IME. Исправлено: на touch при входе
   показывается история, клавиатура открывается касанием поля; поле и кнопки
   остаются над клавиатурой; сокращена подсказка до одной строки.
10. **Порог безопасных колонок** первоначально был излишне строгим (4 вместо 5);
    после замера фактического макета сайта (сайт сам показывает 5 колонок на
    800×454) порог исправлен на 5 (96 dp минимальная ширина карточки), 6/7
    ограничиваются с сообщением; выбор пользователя сохраняется.

11. **Незавершённая загрузка поиска/каталога ошибочно считалась успешной.** После
    исчерпания попыток `verifyPageAfterLoad()` для `search_loading`/`catalog_loading`
    вызывал `markPageVerifiedOk()`, поэтому страница без карточек и без маркера
    пустой выдачи оставалась «успешной» без ошибки и без действий. Исправлено:
    добавлен `PageErrorKind.INCOMPLETE_LOAD` и строка
    `error_incomplete_load`; после 3 проверок (700 мс) показывается ошибка
    «Страница не завершила загрузку…» с «Повторить»/«Назад»/«Выбрать зеркало» и
    сохранённой проверенной целью (query/фильтры/страница); `INCOMPLETE_LOAD` не
    запускает автосмену зеркал, повторы ограничены; позднее появление карточек или
    подтверждённого маркера пустой выдачи до дедлайна обрабатывается как
    успех/пустая выдача. Тесты:
    `Stage3ErrorUiInstrumentedTest.foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`,
    `lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`,
    `Stage3WebViewInstrumentedTest.classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`,
    JVM-проверка `isRetryableForAutoSwitch(INCOMPLETE_LOAD)==false`; протокол
    [STAGE-3-EVIDENCE/protocols/closure-incomplete-load.txt](STAGE-3-EVIDENCE/protocols/closure-incomplete-load.txt).

### Оставшиеся риски

- Вёрстка и DOM сайта могут измениться (селекторы сетки/карточек/поиска,
  проверочные страницы, формат 404 пустого каталога); предусмотрены fallback
  `selector_miss` и консервативный статус «требуется проверка в браузере», но
  потребуется обновление селекторов/маркеров при изменениях сайта.
- Сайт не поддерживает сочетание `filter` с `best/<жанр>/<год>/` и не даёт третьего
  параметра; это ограничение сайта, а не приложения; при появлении новых
  подтверждённых параметров потребуется расширение `CatalogFilters`/`UrlPolicy` с
  тестами.
- Проверка зеркал без cookies/JS не может доказать рабочую страницу за Anubis/
  капчей — статус «требуется проверка в браузере» консервативен; ложное «доступно»
  возможно только при совпадении маркеров рабочего сайта на нерабочей странице
  (маркеры проверяются после проверки challenge/капчи).
- Ошибки 403/5xx/TLS/timeout на реальном сайте не воспроизводились как реальные
  ответы сайта (стенд/изолированная подмена); на реальном сайте проверены 404,
  офлайн, проверочная страница, пустые выдачи и незавершённая загрузка на
  синтетических документах. T58 в части реальных 403/5xx остаётся частичной.
- Недоступный перевод: на проверенных доступных гостевых тайтлах все переводы
  переключались; живой ответ сайта об ошибке/premium-переводе без входа/Premium не
  получен. Сообщение сайта и безопасный Back проверены только стендовой
  симуляцией штатного обработчика сайта (T80 — частично).
- Реальное воспроизведение/возврат позиции: в closure на touch фильм «Матрица»
  воспроизводился до ~33 с и «Продолжить» вернуло позицию 50.42 с (2 касания из
  меню), но полный сценарий T53 (серия/42:10/откаты 0/3/5/10), реальный
  fullscreen/поворот и проверка на приставке не выполнялись; ранее на
  TV-эмуляторе MediaCodec ограничивал воспроизведение. T53/T55/T61/T62 остаются
  частично проверенными/открытыми.
- Плотность/диалоги проверены на TV 1920×1080 и touch 800×454; на других
  разрешениях/шрифтовых масштабах и реальной приставке требуется ручная проверка.
- API 24 образа нет; использован API 28 (WebView 66); на реальном API 24
  желательна отдельная проверка.

### Самостоятельные решения

- История поиска: таблица `search_history` с `id/query_key/query_text/used_at`,
  ключ — нормализованная строка в нижнем регистре, при повторе сохраняется
  последний введённый регистр; лимит 20, `DELETE` старше top-20.
- Живые подсказки восстанавливаются структурированно (`sessionStorage v2`, TTL 1 ч,
  до 10 ссылок, same-origin, без HTML), выдача поиска — повторным запросом сайта
  по URL, без хранения HTML.
- Плотность: минимальная ширина карточки 96 dp, боковые поля 40 dp; на 800×454
  безопасный максимум 5 (совпадает со штатной вёрсткой сайта); `catalog_columns`
  хранит выбор пользователя, эффективное число считается по `screenWidthDp`.
- Проверка зеркал: HEAD всегда первым; один GET при 200/403/405/501; 200
  классифицируется по телу (challenge → browser_check, маркеры сайта → available,
  иначе browser_check); таймауты 3,5/4 с, бюджет одного зеркала 4,5 с, пакета
  9,5 с, 3 потока, редиректы ≤3; `onDestroy`/закрытие диалога отменяют сессию.
- Ошибки: 404 пустого каталога/поиска по тексту сайта переводится в пустую выдачу;
  повтор не использует `about:blank`/`clearHistory`; проверочная страница
  перепроверяется с задержкой до ~5 с, чтобы не мешать штатному решению Anubis.
- `rules.json` не изменялся; удалённые правила и SHA-пин не тронуты.

### Что проверить на реальной приставке/устройстве

1. Пульт/D-pad: фокус в новом диалоге поиска (поле → строки → «Удалить»/«Очистить»),
   в диалоге зеркал (строки, «Проверить»/«Закрыть»), на `error_view`/`empty_view`;
   возврат фокуса после закрытия диалогов и после Back из карточки.
2. Реальный TV/пульт с Anubis-проверкой: не показывать ошибку преждевременно, пока
   сайт решает проверку; при реальной капче — статус «требуется проверка в
   браузере» и повтор/выбор зеркала.
3. Touch 800×454 и другие размеры/плотности: история поиска с открытой системной
   клавиатурой (разные IME), вставка из буфера, длинные названия при 3–7 колонках,
   отсутствие горизонтальной прокрутки/перекрытий.
4. Реальные 403/5xx/TLS/timeout на сетевом оборудовании/провайдере; поведение
   автосмены (≤2 попытки, выключена при входе), ручной выбор зеркала с сохранением
   пути/query поиска и предупреждением при активной сессии.
5. Реальное воспроизведение/возврат позиции/переводы (T53/T55/T58/T61/T62),
   поведение MediaCodec на приставке; проверить недоступный перевод и возврат без
   ловушки фокуса.
6. Обновление поверх реальной установленной 1.0.33 с реальными пользовательскими
   данными (проверка на копии/тестовом профиле), сохранность cookies входа и
   WebStorage; на API 24/старом WebView.
7. Недоступный/premium-перевод на реальном контенте с тестовой сессией (без
   реального аккаунта): проверить исходное сообщение сайта и безопасный возврат;
   отдельно замерить путь «Продолжить» через экран истории (3 касания).

### Проверка дерева

Перед сдачей выполнены `git diff --check` и просмотр `git status --short`; в
рабочем дереве сохранены незакоммиченные изменения этапа 2 и добавлены изменения
этапа 3, `SPEC.md`, `README.md`, `STAGE-3-REPORT.md`, `STAGE-3-EVIDENCE/`;
`example/`, ключи и отчёты прошлых этапов не изменялись. Коммит/push/релиз не
выполнялись. Одноразовые AVD `Stage3_TV_API31`, `Stage3_Touch_API30`,
`Stage3_API28` остановлены и удалены после проверок; пользовательские AVD не
затрагивались.

## 9. Закрытие замечаний этапа 3

- **Исправленный дефект:** незавершённая загрузка поиска/каталога (`search_loading`/
  `catalog_loading`) после исчерпания попыток больше не помечается успешной:
  добавлен `PageErrorKind.INCOMPLETE_LOAD`, ошибка «Страница не завершила загрузку…»
  с «Повторить»/«Назад»/«Выбрать зеркало», сохранённой целью (query/фильтры/страница),
  без автосмены зеркал и бесконечных повторов; поздние карточки/подтверждённая
  пустая выдача до дедлайна обрабатываются корректно. Воспроизводимые тесты:
  `Stage3ErrorUiInstrumentedTest.foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`,
  `lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`,
  `Stage3WebViewInstrumentedTest.classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`,
  JVM-проверка `INCOMPLETE_LOAD` (не retryable). Протокол:
  [closure-incomplete-load.txt](STAGE-3-EVIDENCE/protocols/closure-incomplete-load.txt).
- **Финальная сборка:** APK SHA-256 `73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`,
  test APK `d577185060022ef53227724244883821d7672f08220822bdf9350227d57df6c7`;
  63 JVM-теста, **45/45** инструментальных на `Stage3C_TV_API31` /
  `Stage3C_Touch_API30` / `Stage3C_API28`, lint 0 errors/126 warnings, `node --check` OK.
- **T70** — полный live только touch: подтверждены запрос/9 результатов/scrollY=382/
  фокус на исходной карточке после Back; TV/API28 — полный live не выполнялся,
  только отдельные инстр. тесты + JVM + анализ кода (§6.1). Протокол
  [closure-t70.txt](STAGE-3-EVIDENCE/protocols/closure-t70.txt).
- **T74** — live touch (с ограничением результата): «Проверить» не переключает/не
  предупреждает; ручной выбор зеркала из поиска и карточки переносит допустимые
  path/query в URL WebView и при синтетической тестовой сессии показывает
  предупреждение; при этом выбранное зеркало hdrezka.fi ответило HTTP 404 на поиск
  (снимок показывает экран ошибки, не результаты), а снимок карточки пустой и не
  подтверждает загрузку содержимого — внешняя недоступность страницы, не дефект
  переноса адреса. TV/API28 — полный live не выполнялся, только отдельные инстр. +
  JVM + анализ кода (§6.1). Протокол
  [closure-t74.txt](STAGE-3-EVIDENCE/protocols/closure-t74.txt).
- **T78** — полный live только touch: «Популярные + Сериалы», отдельный сброс
  года/жанра через штатную форму «Лучшие», полный сброс, пустая выдача/сброс;
  ограничение сайта (максимум 2 параметра, filter+best не сочетаются; для sort —
  только вкладка `filter=last`) зафиксировано в SPEC/README; TV/API28 — полный live
  не выполнялся (на TV ранее зафиксирован только экран пустого каталога), только
  отдельные инстр. + JVM + анализ кода (§6.1). Протокол
  [closure-t78.txt](STAGE-3-EVIDENCE/protocols/closure-t78.txt).
- **T80** — live touch: Play 2 касания (видео реально играло), «Продолжить» 2 касания
  (возобновление 50.42 с = 0:53−3 с), трейлер и безопасное закрытие, закладка не
  запускает видео и не перехватывает плеер; **частично** по недоступному переводу:
  live-контент с недоступным переводом без входа/Premium не найден, сообщение сайта
  и Back проверены стендовой симуляцией штатного обработчика сайта. Альтернативный
  путь «Продолжить» через историю (3 касания) отдельно не замерялся. Протокол
  [closure-t80.txt](STAGE-3-EVIDENCE/protocols/closure-t80.txt).
- **T82** — полный live только touch: каталог `/series/page/2/?filter=popular` →
  офлайн → ошибка на карточке → сеть → «Повторить» открыл именно карточку → Back
  восстановил страницу/фильтр/scrollY=167.33/фокус, history.length 22→23 (без
  дублей), ещё один Back ушёл на предыдущую страницу; TV/API28 — полный live не
  выполнялся, только отдельные инстр. + JVM + анализ кода (§6.1). Протокол
  [closure-t82.txt](STAGE-3-EVIDENCE/protocols/closure-t82.txt).
- **Оставшиеся частичные проверки:** T80 (недоступный перевод — только стендовая
  симуляция, путь через историю не замерялся), T53/T55/T58/T61/T62 этапа 2
  (реальное воспроизведение/полный T53/реальный fullscreen/реальные 403-5xx;
  статусы не переоценивались), T70/T74/T78/T82 на TV API 31 и API 28 — полные
  live-сценарии не выполнялись (только отдельные инструментальные тесты,
  JVM-тесты и анализ кода); подробности и ограничения — в
  `STAGE-3-CLOSURE-REPORT.md` и разделах 6–8.

Окончательное уточнение формулировок и точные статусы по профилям —
в `STAGE-3-CLOSURE-REPORT.md` §6 (документация/evidence; код не менялся).

Дальше — остановка по условию задания; этап 4 не начинался.
