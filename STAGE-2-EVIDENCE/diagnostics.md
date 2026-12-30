# Диагностические выдержки этапа 2 (санитизировано)

## Сборка, тесты, lint

- Baseline: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` → `BUILD SUCCESSFUL`; 31 JVM-тест, 70 lint warning (0 errors); APK SHA-256 `cb6407cc…`.
- Итог (после исправления повтора миграции): та же команда → `BUILD SUCCESSFUL`; 48 JVM-тестов (0 failures); 21 инструментальный тест (0 failures) на TV API 31, touch API 30 и API 28; 108 lint warning (0 errors); APK SHA-256 `3395dfac23b07651de3d2014e3e28461d59d1f1349af5e5f4b3805cc9b515893`.
- `node --check android/app/src/main/assets/tvkeys.js` → OK.
- Состав JVM-тестов: `UrlPolicyTest` (6), `LaunchPolicyTest` (5), `HistoryRulesTest` (6), `ResumeEntryTest` (5), `AdBlockerTest` (8), `ExampleUnitTest` (1), `MirrorManagerTest` (10), `RulesIntegrityTest` (3), `NavigationGuardTest` (4).
- Состав androidTest: `LibraryStoreInstrumentedTest` (8), `LegacyResumeImporterInstrumentedTest` (4), `DataPreservationInstrumentedTest` (2), `WebViewJsInstrumentedTest` (3), `MainActivityUiTest` (3), `ExampleInstrumentedTest` (1) — всего 21.

## T46 — обновление 1.0.33 → этап 2 (TV API 31)

База: 10 синтетических записей JSON (2 фильма, 2 эпизода одного сериала,
сериал с другой озвучкой, мультфильм/анимация/документальный, зеркало `hdrezka.ag`,
досмотренный флаг), настройки `seek_step=30`, `resume_rewind=5`, `subtitle_scale=125`,
`mirror_mode=1`, `autoplay_resume=false`, `resume_enabled=true`, `last_mirror=https://hdrezka.ag`.
Перед обновлением через WebView DevTools установлены тестовые cookie
`stage2_upgrade_cookie=...` и `localStorage.stage2_upgrade_storage=keep`; их значения
в отчёт не переносятся.

После `adb -s emulator-5554 install -r app-debug.apk` (без uninstall/wipe) и запуска:

```
legacy_import_count    10
legacy_import_skipped  0
legacy_import_state    done
legacy_source_kept     0
history                10   (cards 9: два эпизода сериала 201 на одной карточке)
favorites              0
favorite_categories    0
```

- Старый `shared_prefs/hdrezka_resume.xml` после полного переноса содержит пустой `<map />`.
- `updated_at` всех 10 записей сохранены (1000…10000), `time_sec/duration_sec` и
  `season/episode/translator/subtitle` сохранены; `finished=1` у досмотренного
  документального фильма; `translator_name` пуст (технический ID `7` не показан как название).
- Настройки после обновления: `seek_step=30`, `resume_rewind=5`, `subtitle_scale=125`,
  `mirror_mode=1`, `resume_enabled=true`, `autoplay_resume=false`, `cursor_control=true`;
  (поле `last_mirror` обновлено приложением на рабочее зеркало `hdrezka-home.tv`).
- Тестовые cookie и WebStorage после `install -r` присутствуют (`cookie: keep`, `storage: keep`).
- Повторный холодный запуск: `history=10`, импорт повторно не выполнялся.
- Повтор с `resume_enabled=false`: импортировано 10 записей, `start_destination` по
  умолчанию `legacy`; при запуске главная без вопроса/автопродолжения, в меню нет
  «Продолжить» и «История» (снимок `tv_upgrade_resume_off_drawer.png`), данные в БД на месте.

## T47/T54 — миграция и подавление удалённых записей

Автотесты (реальный SQLite/SharedPreferences):
`LibraryStoreInstrumentedTest.legacyImportIsAtomicDocumentedAndNeverResurrectsDeletedHistory`,
`LibraryStoreInstrumentedTest.migrationOrchestrationHandlesValidBrokenPartialAndCrashCleanup`,
`LegacyResumeImporterInstrumentedTest` (битый JSON, пустые/неполные поля, испорченный элемент).
Проверяются: откат при сбое до commit (`onBeforeCommit`), повторный импорт при
`legacy_import_state=done`, очистка остатка при явной очистке истории, частичный
перенос с `legacy_source_kept=1`, удалённые записи не возвращаются.

Новый тест `LibraryStoreInstrumentedTest.parseErrorAllowsRetryAfterSourceFixWithoutDuplicates`:
`{broken json` → `ParseError`, `history=0`, `meta=parse_error`, исходник в
`hdrezka_resume/resume_entries` сохранён; повтор при битом источнике → снова
`ParseError`, `history=0`, исходник на месте; после замены на исправленный JSON
(дубль фильма с двух зеркал + серия) → `Imported(count=3, skipped=0,
keptSource=false)`, `history=2`, `time_sec=200/updated_at=222` у фильма,
сезон/серия/озвучка/субтитры серии сохранены, `meta=done`, старый ключ удалён
только после проверки; следующий `migrate()` → `AlreadyDone`, `history=2`.
Тест и весь набор 21/21 пройдены на touch API 30, TV API 31 и API 28.

Ручная проверка T54 на touch API 30 (реальная карточка «Матрица», синтетическая
запись истории): удаление записи из истории → отправка `progress` через `tvHost`
с актуальным `pageToken` → `history=0`; отправка `userPlay` и повторный `progress`
→ `history=1` (`time_sec=350`, «Матрица»). Старый JSON после очистки истории
удаляется (`clearLegacyRemainder`), избранное и категории сохраняются (`favorites=1`).

## T56 — режимы старта (touch, авиарежим/реальный сайт)

- `legacy` + `autoplay_resume=true` + пригодная запись: `onPageStarted
  https://hdrezka-home.tv/films/501-long-film.html` (автооткрытие последней записи).
- `legacy` + `autoplay_resume=false`: главная + вопрос «Продолжить просмотр?» (TV-снимки).
- `home` + `autoplay_resume=true` + пригодная запись: один `onPageFinished https://hdrezka-home.tv/`,
  без автопродолжения/вопроса (явный раздел важнее).
- `search`: при открытии окна главная не загружается; ранний ввод `Matrix` передан
  после загрузки сайта → `https://hdrezka-home.tv/search/?do=search&subaction=search&q=Matrix`;
  «Отмена» загружает главную.
- `history`: локальный экран без загрузки сайта; при `resume_enabled=false` открывается
  главная, `start_destination=history` сохраняется.
- `favorites`: локальный экран; пустое состояние с пояснением и кнопкой каталога.
- `last_page`: `last_route_relative=/films?page=2` → открыт `/films/`; недопустимый
  маршрут `/search/?q=private` отклонён → главная; при смене режима маршрут не хранится.
- Некорректное `start_destination=bogus` на пустой БД: открыта главная (офлайн —
  один экран ошибки), меню и пустые списки доступны.

## T58 — сеть, ошибки, зеркала, активная сессия

- Touch, авиарежим: локальное избранное работает; открытие карточки → нативный
  экран ошибки, `last_route` не сохранён, запись избранного на месте.
- Возврат сети → «Повторить»: `MainActivity.onPageStarted
  https://hdrezka-home.tv/films/action/87704-ulichnyy-boec-2026-latest.html`;
  карточка открылась, звезда показывает сохранённое избранное.
- HTTP 404 основного документа: `Main frame HTTP 404` → `onPageError`, нативный
  экран «Не удалось открыть страницу (HTTP 404)», звезда скрыта; повтор ведёт на ту же цель.
- Синтетическая активная сессия (`dle_user_id=...` установлена через WebView и
  пережила перезапуск): в офлайне только одна ошибка `https://hdrezka-home.tv/`,
  без попыток автосмены; ручной выбор `hdrezka.ag` показывает «Сменить зеркало?»
  с предупреждением о повторном входе.
- Автосмена (лимит 2, режим/сессия) и 403 без смены покрыты `MirrorManagerTest` и
  проверкой `onPageError` (403 не входит в retryable-ветку).

## T59 — очистка кэша и сохранность данных (touch API 30)

Перед очисткой: `cache/library_posters/{a.thumb 40000 Б,b.thumb 20000 Б}` (итого
58.6 КБ), `cache/updates/control-test.apk` (128 Б), `files/rules_synthetic.json`,
тестовые cookie и `localStorage` на `hdrezka-home.tv`, БД (3 избранных, 3 истории,
3 категории), настройки. После «Отмена» файлы на месте. После подтверждения и
`clearCacheNow()` + повторной очистки:

```
cache/library_posters: пусто (0 Б, файлов 0)
cache/updates/control-test.apk: 128 Б — сохранён
files/rules_synthetic.json: сохранён
shared_prefs: hdrezka_settings.xml, updater.xml, remote_rules.xml, hdrezka_resume.xml — на месте
cookie: keep, storage: keep (после перезапуска)
SQLite: favorites=0 после отдельной очистки избранного, history=3, categories=3 («Драма», «Для долгих зимних вечеров», «Пустая»)
```

## T60 — ошибка БД и повтор

`run-as chmod 000 databases/hdrezka_library.db` → при старте «Избранное»:
понятный экран ошибки «Не удалось открыть локальную библиотеку: …» и кнопка
«Повторить»; после `chmod 660` и нажатия «Повторить» открылся список из 3 записей
(данные не потеряны, автоматического удаления БД нет). Повреждённый постер и
лимит 50 МиБ проверяются `LibraryStoreInstrumentedTest.posterCacheLimitsDecodeAndClearOnlyItsFiles`.

## T62 — два касания от выдачи до Play (touch API 30, реальный сайт)

Выдача поиска «Матрица» → касание карточки «Матрица»
(`/films/fiction/981-matrica-1999-latest.html`) → касание кнопки Play в плеере:
`video.paused=false`, `duration=8201.652`; через несколько секунд `currentTime=0.35`,
`readyState=4`, затем эмуляторный `cr_MediaCodecBridge: Failed to release output
buffer` переводит видео в паузу (`paused=true`). Это ограничение кодека
эмулятора (аналогично отмеченному в этапе 1.2), а не навигации/касаний.

## Прочее

- T49 (реальная карточка): до запуска видео звезда «В избранное»; после нажатия —
  «Убрать из избранного» (заполненная), в БД 1 избранное, история 0; после
  перезапуска состояние сохранилось; быстрое двойное нажатие не создало дублей
  (уникальный ключ карточки); снятие → Snackbar «Отменить» → восстановление (БД 1).
- T50 (touch): создание «Test», попытка дубликата «test» (ошибка), переименование
  в «Renamed», перемещение записи, удаление категории с переносом в «Без категории»,
  пустой фильтр «Драма (0)»; ошибки пустого/длинного/служебного/дублирующегося
  имени покрыты `HistoryRulesTest` и `LibraryStoreInstrumentedTest`.
- T57: `MainActivityUiTest.favoritesFilterAndOverlaySurviveActivityRecreate` —
  пересоздание Activity сохраняет экран/фильтр/список; ручной HOME+возврат на
  карточке не вызвал повторной загрузки (`logcat` без `onPageStarted/onPageFinished`).
- T11 (регрессия): вход в HTML5 fullscreen на карточке и выход системным Back
  (снимки `touch_fullscreen_entered.png` / `touch_fullscreen_exited.png`), Activity остаётся активной.
