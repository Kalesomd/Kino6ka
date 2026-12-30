# STAGE-2-REPORT — локальная библиотека, история, запуск и кэш

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
один `MainActivity`, один основной `WebView` + PlayerJS, без новых зависимостей.
**Статус:** реализация этапа 2 выполнена и проверена; отчёт не означает приёмку
владельцем. Непройденные/частичные проверки перечислены явно.

## 1. Итог для владельца

| Направление | Что сделано | Статус |
|---|---|---|
| Основа | SQLite-библиотека `hdrezka_library.db` (платформенный `SQLiteOpenHelper`, без Room/KSP), миграция старого JSON, ключи карточек без хоста, связывание path→ID, сохранение настроек/cookies/WebStorage, обновление поверх 1.0.33 через `adb install -r`; сборка/тесты на TV, touch и API 28 | **реализовано и проверено**; реальный вход на сайте не выполнялся (использована синтетическая cookie); сквозное воспроизведение видео на эмуляторе ограничено MediaCodec |
| 2.1 Избранное и категории | Звезда на карточке до запуска видео, «Без категории», категории (создание/переименование/удаление/перемещение), фильтры и счётчики, отмена удаления, постеры (HTTPS, лимиты, LRU 50 МиБ), работа без сети, отдельный экран избранного | **реализовано и проверено** (реальный сайт + синтетические данные + androidTest) |
| 3.1 История | Отдельный экран и «Продолжить», 100 уникальных записей, пороги 15 с/95%/`ended`, откат 0/3/5/10 с, «Смотреть сначала», удаление с отменой, очистка с подтверждением, миграция 10 записей, подавление возврата удалённого, работа без сети | **реализовано и проверено**; восстановление позиции на реальном видео — **частично проверено**: логика/JS подтверждены WebView-тестом, сквозной возврат «42:10 → 42:07» на реальном видео не воспроизведён на эмуляторе из-за остановки потока MediaCodec |
| 2.4 Стартовый раздел | Настройка «При запуске» с ID `legacy|home|search|history|favorites|last_page`, приоритет восстановленного состояния/настройки/допустимости, локальные экраны без загрузки сайта, ранний поиск, последний безопасный маршрут | **реализовано и проверено** (unit + динамические запуски всех ветвей) |
| 2.10 Кэш и данные | Экран «Кэш и данные», «Веб-страницы: размер недоступен», фактические размер/лимит обложек, количество истории/избранного; раздельная очистка кэша/истории/избранного; сохранение cookies, WebStorage, настроек, библиотеки, правил, `cacheDir/updates` | **реализовано и проверено** (до/после/отмена/повтор/перезапуск) |

Частично/заблокировано: T53 — восстановление позиции на реальном видео проверено частично (реальный таймкод не воспроизведён из-за MediaCodec; JS/логика подтверждены), T55/T61/T62 в части
активного видео/fullscreen на TV/поворота экрана, T58 в части реальных 403/5xx
(проверены кодом и unit-тестами, не сгенерированы сайтом), T2/T16/T19/T26/T28/
T35/T36/T40 — регрессии старого плеера/ввода без изменённого кода проверены
частично (см. раздел 6). API 24 образа в SDK нет — использован ближайший API 28.

## 2. Исходное состояние и окружение

- **Git:** HEAD `028411883fab8aa7c16ee73fa84914317d55e2ba` (`1.0.33`), коммиты/теги/релизы
  не создавались. До правок `git status --short` содержал только неотслеживаемые
  материалы прошлых этапов (`OPENCODE-STAGE-1.md`, `OPENCODE-STAGE-2.md`,
  `STAGE-1-*.md`, `STAGE-1-EVIDENCE/`); отслеживаемые файлы были чистыми.
  Итоговый статус — см. раздел «Проверка дерева» ниже и `STAGE-2-EVIDENCE/README.md`.
- **Базовая debug-сборка** из неизменённого `android/` во временной копии
  `/tmp/stage2-baseline.0KjaF6/android` (без `keystore.properties`, ключей,
  `local.properties`, `.gradle`, build-каталогов):
  - версия 1.0.33 / 10033; подпись `CN=Android Debug`, SHA-256 сертификата
    `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`;
  - APK SHA-256 `cb6407ccd2e6478f623d30232d35a7111fb7b160984731490475f7bf48570b4a`;
  - `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
    → `BUILD SUCCESSFUL`; 31 JVM-тест (0 сбоев), 70 lint warning (0 ошибок).
- **Итоговая сборка** из рабочего дерева через свежую временную копию
  `/tmp/stage2-build/android`:
  - 1.0.33 / 10033, та же debug-подпись (SHA-256 сертификата совпадает с базовой);
  - APK SHA-256 `3395dfac23b07651de3d2014e3e28461d59d1f1349af5e5f4b3805cc9b515893`
    (размер 7 359 890 Б), androidTest APK `629 877 Б`;
  - `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
    → `BUILD SUCCESSFUL` (29 с); 48 JVM-тестов (0 сбоев), 108 lint warning (0 ошибок;
    рост с 70 — новые предупреждения `UseKtx`/`UseCompatLoadingForDrawables`/`ButtonStyle`/`Autofill`,
    ошибок нет); `node --check tvkeys.js` — OK.
- **Инструменты:** JDK 21.0.10, Gradle 9.4.1, Kotlin 2.3.0, Android SDK build-tools
  37.0.0, platform-tools 37.0.0, Android Emulator 37.3.10.0, Node 24.14.1,
  sqlite3 3.50.6.
- **Одноразовые AVD (созданы заново, не затрагивали пользовательские AVD; остановлены и удалены):**
  - `Stage2_TV_API31`: Android 12 (API 31), google-tv, arm64-v8a, 1920×1080,
    плотность 320, пульт/D-pad, WebView 91.0.4472.114. Ввод — D-pad/OK/Back,
    курсор включён/выключен настройкой.
  - `Stage2_Touch_API30`: Android 11 (API 30), google_apis, arm64-v8a, 800×454,
    плотность 240, multi-touch, `hw.keyboard=no`, Gboard, WebView 91.0.4472.114.
    Ввод — касания/жесты/системная клавиатура.
  - `Stage2_API28_Storage`: Android 9 (API 28), google_apis, arm64-v8a, 800×454,
    плотность 240, WebView 66.0.3359.158 (замена отсутствующего образа API 24).
  - После проверок: `adb emu kill`, `avdmanager delete avd` для всех трёх;
    `emulator -list-avds` содержит только исходные AVD пользователя.
- **Обновление:** на TV сначала установлена базовая debug-сборка (`adb -s emulator-5554
  install -r baseline.apk`), внесены 10 синтетических записей/настройки/тестовые
  cookie/WebStorage, затем без удаления и без wipe — итоговая debug-сборка
  `adb -s emulator-5554 install -r app-debug.apk`; `firstInstallTime` сохранён,
  `lastUpdateTime` изменился. Отдельно повторено с `resume_enabled=false`.
  Чистые установки/инструментальные тесты выполнялись отдельно от обновления.
- **Сеть:** реальный сайт `https://hdrezka-home.tv/` был доступен в WebView;
  вход не выполнялся. Для воспроизводимых проверок использованы синтетические
  записи, локальный HTML в WebView-тестах, синтетические файлы и тестовые cookie.

## 3. Изменения спецификации

`SPEC.md` обновлён первым (версия 0.5) и сверен с реализацией. `README.md`
обновлён для пользователя; исторические QA-упоминания не переписывались.

| Прежнее поведение (1.0.33 / старая SPEC) | Новое поведение | Раздел SPEC | Реализация | Проверка |
|---|---|---|---|---|
| История — до 10 записей JSON в `hdrezka_resume`, ключ с полным URL/хостом | SQLite `hdrezka_library.db`; 100 уникальных записей; ключ `kind+ID`/`kind+канонический путь` + сезон/серия; SQLite индексы и транзакции | FR-4, FR-12, §4 | `LibraryStore.kt`, `LibraryModels.kt`, `PlaybackTracker.kt`, `UrlPolicy.kt` | JVM `HistoryRulesTest`, `UrlPolicyTest`; android `LibraryStoreInstrumentedTest`, `LegacyResumeImporterInstrumentedTest`, `WebViewJsInstrumentedTest` |
| Нет избранного/категорий; на карточке нет звезды | Локальные карточки, избранное, категории, звёздный переключатель до запуска видео, постеры в `cacheDir/library_posters` ≤ 50 МиБ | FR-11, §4, §7 | `LibraryStore.kt`, `PosterCache.kt`, `LibraryListAdapter.kt`, `MainActivity.kt`, `tvkeys.js` | android `LibraryStoreInstrumentedTest`, `MainActivityUiTest`; ручные T49–T50 |
| Нет выбора стартового раздела: всегда «Как раньше» | «При запуске»: `legacy/home/search/history/favorites/last_page`; локальные экраны без загрузки сайта; безопасный последний маршрут | FR-13, FR-4, §14 | `LaunchPolicy.kt`, `SettingsStore.kt`, `MainActivity.kt` | JVM `LaunchPolicyTest`; android `MainActivityUiTest`; ручные T45/T56 |
| Нет экрана кэша; очистка не определена | «Кэш и данные»: размер WebView недоступен, обложки фактически/50 МиБ, счётчики; очистка только `WebView.clearCache(true)` + собственные миниатюры; сохранность остального | FR-14, §4, §7 | `CacheManager.kt`, `PosterCache.kt`, `MainActivity.kt` (`loadCacheSnapshot`/`clearCacheNow`) | android `DataPreservationInstrumentedTest`, `LibraryStoreInstrumentedTest`; ручной T59 |
| `resumeEnabled` только скрывал пункт; не было нативной истории/удаления/отмены | Отдельные «История», действия, отмена, очистка; при выключении скрыты зависимые действия, данные сохраняются; миграция старого JSON | FR-4, FR-12, FR-14 | `LegacyMigration.kt`, `LegacyResumeImporter`, `MainActivity.kt`, `WebViewConfigurator.kt` | android `LibraryStoreInstrumentedTest`, `LegacyResumeImporterInstrumentedTest`; ручные T54/T55 |
| A6 противоречил публичному обновлению без токена | Зафиксировано: публичный GitHub API без токена, SHA-256 + подпись; Updater не переделывался | §3 A6, FR-5 | без изменений `Updater.kt` | существующие проверки/код |
| FR-4 не оговаривал `video::cue` и DOM-субтитры | Явно: размер применяется только к нативным WebVTT `video::cue`; DOM-слой PlayerJS не масштабируется | FR-4, FR-9, §13 | `tvkeys.js` (без изменения логики выбора дорожек) | регрессия T40 — по коду/частично |
| T5–T7/T37–T43 описывали старое «Продолжить» / ошибки | Уточнены пороги 15 с/95%/`ended`, откат, «Смотреть сначала», сохранение цели ошибки (включая 403/404/5xx и порядок callback HTTP-ошибки) | FR-4, FR-8, §11 | `MainActivity.kt`, `WebViewConfigurator.kt`, `tvkeys.js` | T37–T43, `WebViewConfigurator` order fix, T58/T60 |
| В меню не было новых разделов, на 800×454 диалоги обрезались | Добавлены «Избранное», «История», «При запуске», «Кэш и данные»; компактное меню на малой высоте; собственные компактные диалоги действий/подтверждения/ввода | FR-6, FR-9, FR-10, FR-11, §14 | `activity_main.xml`, `library_overlay.xml`, `dialog_*.xml`, `MainActivity.kt` | ручные T61/T62; android `MainActivityUiTest` |
| README не описывал новые сценарии/офлайн/кэш | Добавлены сценарии, значения по умолчанию, поведение при выключенном «Продолжить», ограничения офлайна, сохранность при очистке, диапазон T1–T64 | README | `README.md` | сверено с реализацией |

Разрешённые противоречия: убрано упоминание лимита 10 записей и ключа с хостом
из действующих разделов; старт по умолчанию — `legacy`; состав меню приведён к
фактическому; обновления публичные без токена.

## 4. Реализация

### Файлы и назначение

Изменены:

- `android/app/src/main/java/io/github/kalesomd/hdrezka/MainActivity.kt`:
  интеграция библиотеки, миграции, старта, нативных экранов, звёздного
  переключателя, истории, кэша, диалогов и исправлений ошибок. Ключевые методы:
  `initializeLibraryAndStart` (строка ~1634), `performColdStart` (~1720),
  `startResume` (~1928), `applyPendingResume` (~1985), `onCardMetaMessage` (~2083),
  `showUndoSnackbar` (~2185), `removeFavoriteWithUndo` (~2201),
  `onProgressMessage` (~2255), `openLibraryScreen` (~2419),
  `refreshFavoritesData` (~2733), `showActionListDialog` (~3029),
  `showConfirmDialog` (~3122), `showTextInputDialog` (~3264),
  `refreshHistoryData` (~3474), `deleteHistoryWithUndo` (~3612),
  `clearHistoryNow` (~3681), `clearCacheNow` (~3781), `clearFavoritesNow` (~3819),
  `onPageError` (~4055), `showMirrorDialog` (~4112), а также `dispatchKeyEvent`,
  `onSaveInstanceState`/`onCreate` (восстановление), `updateStarButton`, `onStarClicked`.
- `WebViewConfigurator.kt`: буферизация main-frame HTTP-ошибок до `onPageStarted`
  (`pendingMainFrameHttpError`) и вызов после старта/перед `onPageFinished` —
  исправляет порядок WebView 91, из-за которого HTTP 404/403/5xx терялись.
- `WebBridge.kt`: новые типы сообщений `cardMeta`, `resumeStatus`, `userPlay`
  при сохранённой проверке origin/главного фрейма.
- `SettingsStore.kt`: `startDestination` (`legacy|home|search|history|favorites|last_page`),
  `lastRoute` (`last_route_relative`), существующие настройки/значения по умолчанию сохранены.
- `PlaybackTracker.kt`: приём JSON прогресса через `LibraryStore` вместо `ResumeStore`;
  валидация URL/типа/года/постера, нормализация сезона/серии.
- `android/app/src/main/assets/tvkeys.js`: `TITLE_PAGE` согласован с `rules.json`
  (опциональный жанровый подпуть), `pageToken` во всех сообщениях, сбор
  `cardMeta` без `<video>`, прогресс с озвучкой/субтитрами, `tvResume` с
  поиском/активацией перевода и серии, откатом, проверкой результата и
  ограничением попыток, `startOver`, `cancelResumeInternal`, `userPlay`.
- Ресурсы: `activity_main.xml` (звезда, пункты меню, настройки, компактное меню),
  `strings.xml` (все новые строки, включая «ОК»/«Отмена» и HTTP-код), новые
  `library_overlay.xml`, `item_library.xml`, `dialog_action_list.xml`,
  `dialog_confirm.xml`, `dialog_text_input.xml`, `bg_*.xml`, `ic_star_*.xml`,
  `ic_poster_placeholder.xml`.
- `SPEC.md`, `README.md` — контракт и пользовательская документация.

Добавлены:

- `LibraryStore.kt`: схема SQLite v1, все операции, миграция с проверкой чтением,
  лимит истории, транзакции/синхронизация.
- `LibraryModels.kt`: модели, `TitlePolicy`, `HistoryRules`, `CategoryNameValidator`,
  `LegacyResumeImporter` (разбор JSON до `loadUrl`).
- `LegacyMigration.kt`: оркестрация миграции и `clearLegacyRemainder`.
- `UrlPolicy.kt`: строгая проверка HTTPS-хостов, путей/маршрутов/постеров,
  канонические пути и ключи карточек, `sameRelativeCardPath`, `safeRouteFromUrl`.
- `LaunchPolicy.kt`: `StartDestination` и чистая `LaunchPolicy.decide`.
- `PosterCache.kt`: ленивая HTTPS-загрузка без cookies, проверка каждого редиректа,
  лимиты 4 МиБ/4096 px/360 px, LRU 50 МиБ, поколение очистки от гонок.
- `CacheManager.kt`: снимок управляемых размеров/счётчиков и форматирование байт.
- `LibraryListAdapter.kt`: `BaseAdapter` с ViewHolder, пагинацией и отменяемой
  ленивой загрузкой постеров.
- Тесты: `UrlPolicyTest.kt`, `LaunchPolicyTest.kt`, `HistoryRulesTest.kt` (JVM);
  `LibraryStoreInstrumentedTest.kt`, `LegacyResumeImporterInstrumentedTest.kt`,
  `DataPreservationInstrumentedTest.kt`, `WebViewJsInstrumentedTest.kt`,
  `MainActivityUiTest.kt` (androidTest).

### База данных, ключи, индексы, лимиты

`hdrezka_library.db` (version 1, `SQLiteOpenHelper`, `onConfigure` включает FK,
`onDowngrade` бросает исключение — автоматического удаления/пересоздания БД нет):

- `cards(card_key PRIMARY KEY, kind, content_id, path, title, year, poster_url,
  created_at, updated_at)`; уникальные индексы `(kind, path)` и частичный
  `(kind, content_id) WHERE content_id IS NOT NULL AND content_id != ''`.
- `favorite_categories(id AUTOINCREMENT, name, name_key UNIQUE, sort_order,
  created_at, updated_at)`.
- `favorites(card_key PRIMARY KEY REFERENCES cards ON UPDATE CASCADE ON DELETE CASCADE,
  added_at, category_id REFERENCES favorite_categories ON DELETE SET NULL)`;
  индексы `(category_id, added_at DESC)`, `(added_at DESC)`.
- `history(id AUTOINCREMENT, card_key REFERENCES cards ON UPDATE CASCADE ON DELETE CASCADE,
  season, episode, translator, translator_name, subtitle, time_sec, duration_sec,
  updated_at, finished, UNIQUE(card_key, season, episode))`;
  индексы `(updated_at DESC, id ASC)`, `(card_key, updated_at DESC)`.
- `meta(key PRIMARY KEY, value)` — состояние импорта (`legacy_import_state`,
  `legacy_import_count`, `legacy_import_skipped`, `legacy_source_kept`).

Ключ карточки: `card:<kind>:id:<contentId>` при валидном ID, иначе
`card:<kind>:path:<канонический путь>`; хост и query/fragment не входят.
`kind` всегда согласован с первым сегментом пути; противоречащий ID на другом
пути не объединяется вслепую. При появлении ID у path-карточки обновление
`cards.card_key` и `content_id` выполняется в транзакции с FK `ON UPDATE CASCADE`
и страховочным обновлением `favorites`/`history`; категория и все серии
сохраняются. `updated_at`/`created_at` карточки не заменяют `updated_at` истории.

Лимиты: `MAX_HISTORY_ENTRIES=100` (одна константа в `LibraryModels.kt`),
`POSTER_CACHE_LIMIT_BYTES=50 МиБ`, `POSTER_MAX_BYTES=4 МиБ`,
`POSTER_MAX_DIMENSION=4096`, `POSTER_THUMB_MAX_SIDE=360`, таймауты 8/15 с,
редиректов ≤3, `RESUME_MAX_ATTEMPTS=3`.

### Миграция, ошибки, целостность

- `LegacyResumeImporter.parse` читает `hdrezka_resume/resume_entries` до любого
  `loadUrl`: проверяет URL/путь/тип, пропускает битые элементы, сохраняет
  `updated_at`, не пишет содержимое в лог.
- `LegacyMigration.migrate`: при `parse_error` оставляет исходник в prefs и
  ставит `meta=parse_error`, но **не блокирует повтор**: при следующем
  `migrate()` (после исправления исходных данных) JSON снова разбирается,
  импортируется транзакционно с проверкой чтением и только после успеха
  переводит `meta=done` и удаляет ключ; если данные всё ещё битые или транзакция
  не удалась, исходник остаётся, дубликаты не создаются; при частичном переносе
  (`skipped>0`) ключ остаётся (`legacy_source_kept=1`); при сбое между commit и
  удалением ключа повторный запуск видит `state=done` и только дочищает ключ;
  `clearLegacyRemainder` вызывается при явной очистке истории.
- `LibraryStore.importLegacyEntries` — одна транзакция с чтением после каждой
  записи, финальной проверкой всех ожидаемых ключей, `onBeforeCommit` для теста
  сбоя; дубликаты выбирают более свежий `updated_at`, при равенстве сохраняют
  первый стабильный элемент и полезные поля; `trimHistory` ограничивает 100.
- Все операции с БД/постерами/размерами — в `libraryExecutor`/`posterExecutor`
  (вне UI), запись сериализована; ошибки показываются (тост/экран с «Повторить»),
  БД не удаляется. Для ошибки `MigrationOutcome.Failed` инициализация библиотеки
  считается неуспешной (локальные экраны показывают повтор), главная при этом
  доступна.
- Подавление возврата: удаление текущей записи/очистка истории сразу выставляет
  запрет на путь/ключ и `clearHistoryInFlight`; отложенный `progress`/`onPause`
  не возвращают запись до `userPlay`/осознанного открытия. «Смотреть сначала»
  инвалидирует `pageToken` старой страницы до сброса записи и перехода.
- Возврат к старой версии 1.0.33: старая сборка не знает `hdrezka_library.db`
  и продолжит писать `hdrezka_resume`; новая БД при этом не удаляется, но
  автоматической обратной миграции нет. При повторном обновлении на этап 2
  `legacy_import_state=done` не даст повторно импортировать старый JSON,
  поэтому прогресс, накопленный в откате на 1.0.33, не попадёт в SQLite —
  это осознанное ограничение (обратная миграция не обещается).

## 5. Поведение для пользователя

- **Меню (пульт/тач):** «Продолжить» (если есть пригодная запись), «Избранное»,
  «История» (скрыта при `resumeEnabled=false`), «Поиск», «Главная», «Настройки»,
  «Зеркало», «Плеер», «Обновить страницу», «Назад», «О приложении», «Проверить
  обновления», «Выход» (закреплён внизу). На 800×454 верхний отступ меню уменьшен,
  список прокручивается, заголовок не перекрывает кнопку закрытия.
- **Избранное:** звезда слева снизу над «Назад» (52 dp, скрыта на главной/выдаче/
  ошибках/fullscreen), одно нажатие — «Без категории», повторное — удаление с
  Snackbar «Отменить». Экран: фильтры «Все»/«Без категории»/категории со
  счётчиками, строки с постером/названием (2 строки)/видом/годом/прогрессом,
  кнопки «Продолжить» (для пригодных) и «Действия» (≥48 dp); порядок — новые
  сверху; в действиях «Открыть карточку», «Переместить в категорию», «Удалить».
  «Категории»: создание/переименование/удаление (с подтверждением, переносом в
  «Без категории»), имена 1–40 символов, дубликаты/служебные отклоняются.
- **История:** строки новые→старые (до 100), постер, название (2 строки),
  сезон/серия, название озвучки (при наличии), позиция/длительность или только
  позиция при неизвестной длительности, полоса при известной длительности, дата,
  «Просмотрено». Действия: «Продолжить» (если пригодна), «Смотреть сначала»
  (основное для завершённых), «Открыть карточку», «Удалить из истории» (отмена),
  «Очистить историю» (подтверждение).
- **Запуск:** приоритет — восстановленное состояние Activity → «При запуске» →
  допустимость цели. Таблица:

| Выбор | Действие |
|---|---|
| «Как раньше» (`legacy`, по умолчанию) | при `resumeEnabled` и пригодной записи: `autoplayResume=true` — сразу открыть её; `false` — главная + один раз вопрос; иначе главная |
| «Главная» | главная выбранного зеркала (даже при наличии записи/автозапуска) |
| «Поиск» | нативное поле сразу, при отмене — главная, ранний запрос передаётся один раз после готовности сайта |
| «История» | локальный экран сразу (в т.ч. пустой); при `resumeEnabled=false` — главная, выбор сохраняется |
| «Избранное» | локальный экран сразу; пусто — объяснение и «Перейти в каталог» |
| «Последняя страница» | последний безопасный относительный маршрут на текущем зеркале; нет/недопустим — главная |

  «Последняя страница» хранит только безопасный относительный путь и только в
  этом режиме; поиск/аккаунт/ошибки исключены; при выключенной истории адрес
  карточки не сохраняется/не восстанавливается; очистка истории удаляет
  связанный маршрут карточки. Back с локального экрана холодного старта ведёт на
  главную; из меню возврат сохраняет предыдущую страницу; Back из открытой из
  списка карточки возвращает к тому же фильтру/категории/прокрутке/фокусу.
- **Продолжение и откат:** цель `max(0, time − rewind)` (0/3/5/10 с, по умолчанию
  3 с); JS находит/активирует сохранённые озвучку и серию, при отсутствии не
  переносит позицию, kotlin показывает сообщение и оставляет ручной выбор; не
  более 3 попыток; отмена/навигация/выключение функции отменяет восстановление;
  Back/пересоздание Activity не запускают его повторно. Субтитры включаются через
  `video.textTracks` до 3 повторов; `video::cue` масштабирует только нативные
  WebVTT-дорожки.
- **Выключение «Продолжить»:** прогресс не пишется, скрыты «История»,
  «Продолжить», вопрос, откат, автозапуск; старт «История» ведёт на главную с
  сохранением выбора; сохранённые данные остаются до включения; «Очистить
  историю» доступна в «Кэш и данные».
- **Офлайн:** избранное, история, категории, настройки, удаление и кэш работают
  без сети; для открытия карточки/поиска/просмотра нужен сайт. Ошибка показывает
  «Повторить»/«Выбрать зеркало», повтор ведёт на сохранённую цель (не на
  предыдущий документ); 403 не меняет зеркало, 5xx/DNS/таймаут — автосмена
  только при стартовом отказе, до 2 попыток, без активной сессии; при активной
  сессии ручная смена показывает предупреждение.
- **Диалоги и ввод:** собственные компактные диалоги действий (прокручиваемый
  список строк 48 dp, полное название до 4 строк), подтверждения (заголовок,
  прокручиваемое сообщение, кнопки 48 dp) и ввода (поле + «Отмена»/«ОК» в одном
  ряду, `IME_FLAG_NO_EXTRACT_UI`, чтобы клавиатура не перекрывала кнопки на
  800×454). Back закрывает верхний диалог. В Snackbar «Отменить» корень не
  focusable, кнопка действия focusable — с пульта фокус доходит до «Отменить».
- **Кэш и данные:** «Веб-страницы» — «Размер недоступен», метод
  `WebView.clearCache(true)`; «Обложки» — фактический размер/50 МиБ и число
  файлов; счётчики истории/избранного/категорий. «Очистить кэш» после
  подтверждения вызывает `WebView.clearCache(true)` на UI-потоке и удаляет только
  файлы `cacheDir/library_posters` (с отменой активных загрузок и защитой
  поколением от записи после очистки); отмена не меняет ничего; повторная очистка
  безопасна; успех/частичная ошибка различаются. Не затрагиваются cookies,
  WebStorage, вход, история навигации, БД, настройки, зеркала, `filesDir`
  правила, `cacheDir/updates` и внешние файлы. Отдельные «Очистить историю»
  (удаляет историю, остаток `hdrezka_resume`, маршрут карточки; сохраняет
  избранное/категории) и «Очистить избранное» (сохраняет пустые категории и
  историю, сообщает об этом).

## 6. Сборка и тесты

Команды (в временной копии `android/` без `keystore.properties`, ключей,
`local.properties`, `.gradle/`, build-каталогов; секреты не использовались):

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="/Users/mac/Library/Android/sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
node --check android/app/src/main/assets/tvkeys.js
cd <tmp>/android
./gradlew --console=plain :app:testDebugUnitTest :app:assembleDebug \
  :app:assembleDebugAndroidTest :app:lintDebug
# exit code 0, BUILD SUCCESSFUL
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w -r \
  io.github.kalesomd.hdrezka.test/androidx.test.runner.AndroidJUnitRunner
# exit code 0, OK (21 tests) на TV API31, touch API30, API28
```

- JVM: 48 тестов, 0 сбоев (было 31). Инструментальные: 21 тест, 0 сбоев на
  всех трёх AVD (TV API 31, touch API 30, API 28). Lint: 0 ошибок, 108 warning
  (было 70). Повторная пересборка после исправления миграции:
  `BUILD SUCCESSFUL`, APK SHA-256 `3395dfac23b07651de3d2014e3e28461d59d1f1349af5e5f4b3805cc9b515893`; на каждом из трёх AVD — `OK (21 tests)`.
- **Новый тест миграции**
  `LibraryStoreInstrumentedTest.parseErrorAllowsRetryAfterSourceFixWithoutDuplicates`
  (реальный SQLite + SharedPreferences): битый JSON → `ParseError`, `history=0`,
  исходник в prefs не тронут, `meta=parse_error`; повтор при всё ещё битом
  источнике → снова `ParseError`, `history=0`, исходник на месте; после
  исправления данных (дубль фильма с другого зеркала + серия) повторный
  `migrate()` → `Imported(count=3, skipped=0, keptSource=false)`, в истории
  `2` записи (дубль не создан, выбран более свежий `updated_at=222`), поля
  серии (сезон/серия/озвучка/субтитры) сохранены, `meta=done`, исходник удалён
  только после успешной проверки; повторный запуск → `AlreadyDone`,
  `history=2`. Результат: тест и весь набор 21/21 пройдены на touch API 30,
  TV API 31 и API 28.
- Исходные ошибки: базовые тесты/lint прошли без ошибок (31 тест, 70 warning);
  в ходе этапа исправлены: порядок main-frame HTTP-ошибки в WebView (404/403/5xx
  терялись из-за `onPageStarted` после `onReceivedHttpError`), обрезание диалогов
  и пустых состояний на 800×454, перекрытие кнопок клавиатурой, недоступность
  Snackbar «Отменить» с пульта, `LibraryStore.use` в тесте на API 28 (заменено на
  явный `close`), регрессия D-pad в открытом меню поверх экрана ошибки.
- Относительные ссылки на свидетельства — в `STAGE-2-EVIDENCE/`
  (см. таблицу `STAGE-2-EVIDENCE/README.md`); ссылки `STAGE-2-EVIDENCE/...`
  ведут к материалам в каталоге доказательств.

### Матрица T45–T64

| ID | Статус | Ожидание / факт | Доказательство / тест |
|---|---|---|---|
| T45 | пройдено | Чистая установка/пустая БД/некорректный старт: главная один раз, пустые списки доступны, ошибки чтения обрабатываются | `LaunchPolicyTest` (sanitize), `MainActivityUiTest.historyColdStartEmpty…`, ручной запуск `start_destination=bogus` на пустой БД: один `onPageStarted /`, меню/пустой экран открываются; [touch_favorites_empty_fixed.png](STAGE-2-EVIDENCE/touch_favorites_empty_fixed.png), [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T46 | пройдено | Обновление поверх 1.0.33 с 10 записями: поля/порядок/настройки/«Продолжить» сохранены, повтор не дублирует; повтор с `resume_enabled=false` | Ручное обновление TV (`adb install -r`) + SQLite-запросы: 10 записей/9 карточек, `updated_at` 1000…10000 сохранены, старый ключ пуст, настройки и 10 записей истории сохранены, cookie/WebStorage сохранены; [tv_baseline_before_upgrade.png](STAGE-2-EVIDENCE/tv_baseline_before_upgrade.png), [tv_after_upgrade_prompt.png](STAGE-2-EVIDENCE/tv_after_upgrade_prompt.png), [tv_history_upgrade.png](STAGE-2-EVIDENCE/tv_history_upgrade.png), [tv_upgrade_resume_off_drawer.png](STAGE-2-EVIDENCE/tv_upgrade_resume_off_drawer.png), [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T47 | пройдено | Битый JSON/неполные поля/испорченный элемент/сбой транзакции/сбой между commit и удалением ключа: исходник не теряется, исправные переносятся, повтор безопасен, удалённое не возвращается | `LegacyResumeImporterInstrumentedTest` (4 теста), `LibraryStoreInstrumentedTest.legacyImportIsAtomicDocumented…`, `migrationOrchestrationHandlesValidBrokenPartialAndCrashCleanup`, новый `parseErrorAllowsRetryAfterSourceFixWithoutDuplicates` (ошибка → исправление → повтор → успешный перенос без дублей, исходник удалён только после проверки); [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T48 | пройдено | Один фильм на двух зеркалах/фрагменты; path→ID; одинаковые названия с разными ID; два эпизода; категории сохраняются | `UrlPolicyTest`, `LibraryStoreInstrumentedTest.identityLinksPathToIdAndPreservesCategoriesAndEpisodes`, `historyThresholds…`; T46 TV (2 эпизода сериала, зеркало `hdrezka.ag`) |
| T49 | пройдено | Звезда до видео, метаданные без `<video>`, быстрые нажатия без дублей, перезапуск/удаление/отмена, карточка без истории | `WebViewJsInstrumentedTest.cardMetaWorksWithoutVideoElement`; ручной реальный сайт «Уличный боец»: outline→filled, `favorites=1, history=0`, после перезапуска filled, снятие/«Отменить» восстановило; [touch_real_card_before_star.png](STAGE-2-EVIDENCE/touch_real_card_before_star.png), [touch_real_card_star_added.png](STAGE-2-EVIDENCE/touch_real_card_star_added.png), [touch_real_card_star_removed_snackbar.png](STAGE-2-EVIDENCE/touch_real_card_star_removed_snackbar.png) |
| T50 | пройдено | Две категории, переименование, дубликат/пустое имя, перемещение, удаление категории в «Без категории», удаление закладки не меняет историю; пустые категории | Ручной touch-прогон (Test→Renamed, дубликат «test» с ошибкой, move, delete category, фильтр «Драма (0)», пустое состояние); `LibraryStoreInstrumentedTest.favoritesCategoriesAndUndo…`, `MainActivityUiTest`; [touch_category_input_keyboard2.png](STAGE-2-EVIDENCE/touch_category_input_keyboard2.png), [touch_t50_duplicate_error.png](STAGE-2-EVIDENCE/touch_t50_duplicate_error.png), [touch_t50_after_move.png](STAGE-2-EVIDENCE/touch_t50_after_move.png), [touch_t50_empty_category_filter.png](STAGE-2-EVIDENCE/touch_t50_empty_category_filter.png), SQLite-сводка в [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T51 | пройдено | Два фильма + две серии независимы; смена озвучки обновляет ту же строку; лимит 100, 101-я вытесняет старейшую | `LibraryStoreInstrumentedTest.historyThresholdsUniquenessAndLimit100`, `latestResumableSkipsFinishedAndKeepsFourIndependentEntries`; T46 TV 10 записей/2 эпизода |
| T52 | пройдено | 14/15 с, 94,9/95/95,1%, `ended`, неизвестная длительность, свежая завершённая не выбирается | `HistoryRulesTest` (6), `LibraryStoreInstrumentedTest.latestResumableSkipsFinished…`; [tv_history_upgrade.png](STAGE-2-EVIDENCE/tv_history_upgrade.png) («Просмотрено» у завершённой записи) |
| T53 | частично проверено | Цель 42:10−3=42:07, откаты 0/3/5/10, смена зеркала, отсутствующая озвучка/серия, «Смотреть сначала»; чужой документ отвергается | `WebViewJsInstrumentedTest.cardMetaProgressAndResumeBehaveInWebView` (missing_translator не двигает позицию; успешное продолжение 2527±2, серия/озвучка активны; startOver→0) и `resumeAppliesAllRewindsAndRejectsForeignPage` (0/3/5/10, URL другого зеркала с тем же путём, чужой путь rejected); `UrlPolicyTest`, `HistoryRulesTest`. Реальный end-to-end на видео не завершён: после 2-го касания Play `paused=false`, но MediaCodec эмулятора останавливает поток ([diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md)) |
| T54 | пройдено | Удаление/отмена/очистка, старого JSON нет, отложенные события не возвращают удалённое, избранное/категории на месте | Ручной touch: удаление + «Отменить», очистка истории (favorites=3, categories=3, history=0), перезапуск; CDP-инъекция `progress` после удаления текущей записи → `history=0`, после `userPlay`+`progress` → `history=1`; `LibraryStoreInstrumentedTest` (отсутствие реинкарнации), `DataPreservationInstrumentedTest`; [touch_history_clear_confirm_compact.png](STAGE-2-EVIDENCE/touch_history_clear_confirm_compact.png), [touch_history_cleared_empty.png](STAGE-2-EVIDENCE/touch_history_cleared_empty.png), [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T55 | частично (открыто) | Выключение/включение «Продолжить», в т.ч. при активном видео и старте «История»: запись прекращается, зависимые действия скрыты, данные сохраняются | Ручной touch: переключатель скрыл откат/автозапуск, меню скрыло «История»/«Продолжить», старт «История» при выключенной функции открыл главную и сохранил выбор, после включения история снова открылась с 3 записями; [touch_settings_resume_off_top.png](STAGE-2-EVIDENCE/touch_settings_resume_off_top.png), [touch_settings_resume_off_bottom.png](STAGE-2-EVIDENCE/touch_settings_resume_off_bottom.png), [touch_cold_start_history_when_off.png](STAGE-2-EVIDENCE/touch_cold_start_history_when_off.png), [touch_cold_start_history_on_again.png](STAGE-2-EVIDENCE/touch_cold_start_history_on_again.png). Остановка записи при активном видео проверена по коду (`settings.resumeEnabled` + `cancelPendingResume`), не отдельным длительным прогоном с играющим видео из-за MediaCodec |
| T56 | пройдено | Все 6 режимов, есть/нет записи, оба `autoplayResume`, выключенная история, пустое избранное, ранний ввод поиска | `LaunchPolicyTest` (5), `MainActivityUiTest`; ручные запуски: legacy/autoplay true (автооткрытие пути 501), legacy/autoplay false (главная+вопрос TV), home/autoplay true (главная, без вопроса), search (ранний `Matrix` дошёл до `/search/?q=Matrix`, отмена→главная), history/off→главная, favorites empty, lastpage валидный→`/films/`, недопустимый `/search/?q=private`→главная; [touch_start_search_dialog.png](STAGE-2-EVIDENCE/touch_start_search_dialog.png), [touch_search_results_matrix.png](STAGE-2-EVIDENCE/touch_search_results_matrix.png), [touch_favorites_empty_fixed.png](STAGE-2-EVIDENCE/touch_favorites_empty_fixed.png), [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T57 | пройдено | HOME/возврат, пересоздание Activity, холодный запуск после остановки, Back из карточки в середине списка | `MainActivityUiTest.favoritesFilterAndOverlaySurviveActivityRecreate`; ручной HOME+возврат без повторной загрузки (`logcat` пуст); ручной возврат из офлайн-карточки в список 1000 закладок сохранил позицию (0009); холодный запуск с `favorites` не дублирует старт; [touch_perf_returned_list.png](STAGE-2-EVIDENCE/touch_perf_returned_list.png) |
| T58 | частично (открыто) | Локальные действия без сети, открытие карточки, повтор после сети, 403/404/5xx, зеркало, активная сессия | Ручной touch/TV: локальное избранное без сети, ошибка карточки, после сети «Повторить» открыл ту же карточку, 404 → нативный экран, активная тестовая cookie → нет автосмены, ручной выбор → предупреждение; `MirrorManagerTest` (лимит 2/режим/сессия), `onPageError` (403 не retryable), `UrlPolicyTest`; [touch_offline_favorites.png](STAGE-2-EVIDENCE/touch_offline_favorites.png), [touch_offline_card_error.png](STAGE-2-EVIDENCE/touch_offline_card_error.png), [touch_offline_retry_loaded.png](STAGE-2-EVIDENCE/touch_offline_retry_loaded.png), [touch_404_error_fixed.png](STAGE-2-EVIDENCE/touch_404_error_fixed.png), [touch_mirror_dialog_custom.png](STAGE-2-EVIDENCE/touch_mirror_dialog_custom.png), [touch_mirror_session_warning2.png](STAGE-2-EVIDENCE/touch_mirror_session_warning2.png). Реальные HTTP 403/5xx сайтом не сгенерированы (проверены кодом/тестами); вход синтетический |
| T59 | пройдено | Заполнить кэш/данные, отмена/очистка/повтор/перезапуск; сохранность cookie/WebStorage/настроек/библиотеки/правил/updates | Ручной touch: 58.6 КБ (2 файла)→0 Б; отмена сохранила файлы; повторная очистка безопасна; cookie/WebStorage после перезапуска `keep`; updates/rules/settings/БД сохранены; `DataPreservationInstrumentedTest` (cookie/WebStorage/файлы/БД); [touch_cache_before.png](STAGE-2-EVIDENCE/touch_cache_before.png), [touch_cache_after_clear_top.png](STAGE-2-EVIDENCE/touch_cache_after_clear_top.png), [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |
| T60 | пройдено | Искусственная ошибка записи/БД, повреждённый постер, превышение лимита обложек; нет потери/ложного успеха/зависания | Ручной touch `chmod 000` БД → экран ошибки + «Повторить» → после восстановления прав список из 3 записей; `LibraryStoreInstrumentedTest.posterCacheLimitsDecodeAndClearOnlyItsFiles`, `legacyImportIsAtomic…` (сбой транзакции); [touch_db_error_retry.png](STAGE-2-EVIDENCE/touch_db_error_retry.png), [touch_db_error_retry_success.png](STAGE-2-EVIDENCE/touch_db_error_retry_success.png) |
| T61 | частично (открыто) | TV только пульт, курсор вкл/выкл, все действия, Back, fullscreen, длинные списки; нет ловушек/скрытых кликов/фонового звука | TV: D-pad фокус строк/меню/настроек (прокрутка), действия-диалоги с фокусом, Back возвращает фокус на «Действия», Snackbar «Отменить» достигается D-pad (фокус на кнопке, восстановление записи), курсор вкл/выкл (снимки), списки 1000 записей; полный экран/выход Back проверены на touch (тот же Activity-код), не отдельным TV-видео; фоновый звук при библиотеке — пауза через `__tvPauseForDialog` по коду, без реального аудиопотока из-за MediaCodec; [tv_remote_favorites_focus.png](STAGE-2-EVIDENCE/tv_remote_favorites_focus.png), [tv_history_actions_dialog.png](STAGE-2-EVIDENCE/tv_history_actions_dialog.png), [tv_snack_0.png](STAGE-2-EVIDENCE/tv_snack_0.png), [tv_cursor_on_home3.png](STAGE-2-EVIDENCE/tv_cursor_on_home3.png), [tv_cursor_off_home.png](STAGE-2-EVIDENCE/tv_cursor_off_home.png), [touch_fullscreen_entered.png](STAGE-2-EVIDENCE/touch_fullscreen_entered.png), [touch_fullscreen_exited.png](STAGE-2-EVIDENCE/touch_fullscreen_exited.png) |
| T62 | частично (открыто) | 800×454, длинные русские названия, клавиатура, диалоги, поворот; всё пальцем, от выдачи до Play ≤2 касаний | Touch: длинные названия (2 строки/полное в диалоге), пустые состояния, компактное меню, клавиатура с видимыми полем/кнопками (категории/поиск), диалоги без обрезки, 2 касания выдача→карточка→Play (Play нажат, `paused=false`; кодек эмулятора затем пауза); [touch_favorites_main.png](STAGE-2-EVIDENCE/touch_favorites_main.png), [touch_favorites_actions_dialog.png](STAGE-2-EVIDENCE/touch_favorites_actions_dialog.png), [touch_category_input_keyboard2.png](STAGE-2-EVIDENCE/touch_category_input_keyboard2.png), [touch_t50_duplicate_error.png](STAGE-2-EVIDENCE/touch_t50_duplicate_error.png), [touch_start_search_dialog.png](STAGE-2-EVIDENCE/touch_start_search_dialog.png), [touch_search_results_matrix.png](STAGE-2-EVIDENCE/touch_search_results_matrix.png), [touch_card_matrix_now.png](STAGE-2-EVIDENCE/touch_card_matrix_now.png), [touch_matrix_playing_2taps.png](STAGE-2-EVIDENCE/touch_matrix_playing_2taps.png). Смена направления альбомной ориентации отдельным прогоном не выполнялась (манифест `sensorLandscape`, configChanges сохранены) |
| T63 | пройдено | 1000 закладок без сети: медиана открытия до первого кадра <300 мс на каждом профиле в 5 тёплых прогонах; записаны все значения и первый холодный | Замеры: Touch медиана `cmd_to_rows` 134 мс (internal 50 мс), все 120–139 мс; TV медиана 82 мс (internal 72 мс), все 58–155 мс; холодные отдельно: Touch 620 мс (start TotalTime 514), TV 1217 мс (Total 844); прокрутка/фильтр/возврат проверены; [README.md](STAGE-2-EVIDENCE/README.md) (таблица), [touch_perf_1000_list.png](STAGE-2-EVIDENCE/touch_perf_1000_list.png), [touch_perf_filter_even.png](STAGE-2-EVIDENCE/touch_perf_filter_even.png), [touch_perf_returned_list.png](STAGE-2-EVIDENCE/touch_perf_returned_list.png) |
| T64 | пройдено | Недоверенные URL/сообщения, неверный ID, запоздалый JS, старые сценарии | `UrlPolicyTest` (6), `WebViewJsInstrumentedTest` (pageToken 7/11 в сообщениях, чужой путь rejected), `NavigationGuardTest`, `MirrorManagerTest`, `RulesIntegrityTest`, `AdBlockerTest`, `ResumeEntryTest`; ручной CDP `progress` с актуальным токеном после удаления не восстановил запись; [diagnostics.md](STAGE-2-EVIDENCE/diagnostics.md) |

### Регрессии (применимая часть)

| Тест | Статус | Факт |
|---|---|---|
| T1/T10/T11/T15 | пройдено/частично | Главная/офлайн-ошибка проверены на touch/TV; fullscreen вход/Back на touch ([touch_fullscreen_entered.png](STAGE-2-EVIDENCE/touch_fullscreen_entered.png), [touch_fullscreen_exited.png](STAGE-2-EVIDENCE/touch_fullscreen_exited.png)), Activity остаётся; T15 — возврат из карточки в список с прокруткой (T57) |
| T2/T12/T25/T27/T29 | пройдено | Touch: меню/настройки/поиск/клавиатура/цели 48 dp, 2 касания до Play; TV: поиск нативный диалог/ранний ввод проверен кодом и touch; на TV Gboard не перепроверялся (известное ограничение README) |
| T3/T4/T16/T19/T26/T28/T35/T36/T40 | не запускалось повторно / частично | Код этих сценариев вне изменений этапа 2; автоматические тесты `AdBlockerTest`, `NavigationGuardTest`, `ResumeEntryTest` и др. проходят; воспроизведение/аудио/жесты на эмуляторе ограничены MediaCodec (этап 1.2), субтитры `video::cue` не перепроверялись на реальном потоке |
| T5/T6/T37/T39 | частично/пройдено | T39 (завершённые/95%/`ended`, «Продолжить» выбирает следующую) — тесты и TV-история; T5/T6/T37 — JS-тест 42:07/откаты/серия/озвучка/отсутствие перевода, интеграция реального видео ограничена кодеком; T38 — вопрос/явный старт проверены |
| T7 | пройдено | `HistoryRulesTest`, `LibraryStoreInstrumentedTest`, TV-запись «Просмотрено» и «Смотреть сначала» |
| T18/T42/T43 | пройдено/частично | Синтетическая активная сессия: нет автосмены, ручной выбор показывает предупреждение, цель ошибки сохраняется; `MirrorManagerTest`, `UrlPolicyTest`; реальный вход не выполнялся |
| T41 | пройдено (unit) | `MirrorManagerTest` (до 2 попыток, режим, сессия,后 не переключает); реальные DNS/5xx-попытки не переигрывались |
| T44 | не запускалось повторно | Updater/RemoteRules не переделывались; `RulesIntegrityTest` (3) проходит |

## 7. Сохранность и производительность

- **Обновление T46:** до — 10 записей JSON (2 фильма + 2 серии одного сериала +
  остальные), 9 уникальных карточек; после — `history=10`, `cards=9`,
  `favorites=0`, `favorite_categories=0`, `meta`:
  `legacy_import_count=10`, `legacy_import_skipped=0`,
  `legacy_import_state=done`, `legacy_source_kept=0`; старый
  `hdrezka_resume.xml` — пустой `<map />`. Все `updated_at` (1000…10000),
  `time_sec/duration_sec`, `season/episode`, `translator`, `subtitle`, `finished`
  сохранены; повторный запуск не добавил дублей; после `resume_enabled=false` —
  те же 10 записей/9 карточек в БД и настройки сохранены. Тестовые cookie и
  WebStorage пережили `adb install -r`.
- **Удаление/миграция:** удалённая запись не возвращается ни повторным импортом,
  ни старым JSON (`LibraryStoreInstrumentedTest`), ни отложенным `progress`
  после удаления текущей записи (ручной CDP-тест: 0→0→1 после `userPlay`);
  «Очистить историю» удаляет старый ключ и маршрут карточки, сохраняя избранное
  и категории (3/3/0).
- **Кэш T59:** до — 58.6 КБ (2 файла) обложек + `control-test.apk` 128 Б +
  `rules_synthetic.json` + БД (3 избранных, 3 истории, 3 категории) + настройки
  + тестовые cookie/WebStorage; отмена — все файлы на месте; после очистки —
  0 Б/0 файлов, WebView-размер «недоступен», `control-test.apk`,
  `rules_synthetic.json`, настройки, БД, cookie и WebStorage сохранены; повторная
  очистка пустого кэша безопасна; после перезапуска cookie/WebStorage `keep`.
  Отдельная очистка избранного: favorites=0, categories=3 (включая пустые),
  history=3.
- **T63:** таблица замеров — в `STAGE-2-EVIDENCE/README.md` (все 5 тёплых и
  холодный на каждом профиле). Границы: `internal_ms` — от `openLibraryScreen`
  до первого pre-draw списка; `cmd_to_rows_ms` — от метки `date +%s%3N` на
  устройстве перед inject-командой до той же отрисовки; сеть отключена
  (авиарежим), постеры отсутствуют; холодный включает старт процесса/первичное
  открытие БД и в медиану тёплых не входит. Цель <300 мс выполнена с запасом на
  обоих профилях.

## 8. Оставшиеся вопросы

- **Требует реальной приставки/устройства или доступа к сайту:**
  - полноценное воспроизведение и сквозной возврат «42:10 → 42:07» на реальном
    видео: на эмуляторе после старта потока `cr_MediaCodecBridge` ставит паузу
    (аналогично этапу 1.2); логика JS/БД/политики URL проверена отдельно;
  - реальный вход на сайте (использована синтетическая cookie `dle_user_id`);
    сквозная проверка сохранения сессии после обновления и предупреждения о
    смене зеркала — на реальном аккаунте;
  - реальные HTTP 403/5xx ответы основного документа и автосмена зеркал при
    стартовом отказе (проверены кодом/`MirrorManagerTest`, не воспроизведены
    сайтом вручную);
  - Gboard/пульт на TV для поиска (на эмуляторе TV IME имеет известное
    ограничение пустого окна), а также фоновый звук при открытой библиотеке —
    пауза реализована через `__tvPauseForDialog`, но без реального аудио из-за
    кодека;
  - смена направления альбомной ориентации на 800×454 (манифест
    `sensorLandscape`, configChanges сохранены; отдельный поворот не прогонялся).
- **Ограничения/отступления и принятые решения:**
  - для 800×454 штатные Material/AlertDialog с заголовком и кнопками оставляли
    списку ~39 dp и перекрывались клавиатурой; введены собственные компактные
    диалоги действий/подтверждения/ввода с прокруткой и строкой ввода+кнопок
    (`IME_FLAG_NO_EXTRACT_UI`), это расширение UI в рамках этапа 2;
  - API 24 образа в SDK нет; использован ближайший API 28 (WebView 66), на нём
    пройдены все 21 инструментальный тест и запуск с локальной БД;
  - WebView-кэш не имеет точного API размера — показывается «Размер недоступен»,
    как требует ТЗ; весь `cacheDir` не выдаётся за WebView;
  - при частичном/битом переносе старый JSON остаётся до явной очистки истории;
    при откате на 1.0.33 автоматической обратной миграции нет (прогресс старой
    версии не попадёт в SQLite при повторном обновлении);
  - активная сессия в тестах — синтетическая cookie, без входа и без отправки
    учётных данных; исходный `ResumeStore` оставлен для совместимости/тестов,
    источник истины — `LibraryStore`;
  - восстановление позиции на реальном видео (T53) — частично проверено:
    логика/JS подтверждены, реальный поток на эмуляторе останавливается
    MediaCodec;
  - T55/T58/T61/T62 остаются открытыми частичными проверками с причинами:
    T55 — остановка записи при активном играющем видео проверена кодом, без
    длительного видеопрогона; T58 — не воспроизведены реальные HTTP 403/5xx и
    реальный вход (синтетическая cookie); T61 — fullscreen/аудио проверены на
    touch/по коду, не отдельным TV-видеопрогоном; T62 — смена направления
    альбомной ориентации отдельным прогоном не выполнялась;
  - открытые вопросы будущих этапов (PiP на сенсоре, пропуск титров без
    известной конечной метки, внешний плеер, офлайн-загрузки) в SPEC
    зафиксированы и в этом этапе не проверялись.

### Проверка дерева перед сдачей

- `git diff --check` — ошибок нет.
- `git status --short` — изменены только `README.md`, `SPEC.md`, исходники
  `android/app/src/main/...` этапа 2 и добавлены новые файлы/тесты этапа 2
  (список — в `git status`); материалы прошлых этапов не изменялись; коммиты,
  теги, push и релизы не выполнялись; APK/дампы БД/логи с секретами в
  `STAGE-2-EVIDENCE/` не включены.
