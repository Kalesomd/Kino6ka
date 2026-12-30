# STAGE-4-CLOSURE-REPORT — закрытие замечаний этапа 4

**Что сделано:** исправлены два дефекта, найденные при проверке этапа 4:
режим «До конца фильма/серии» для фильма и подтверждение сохранения перед
автопереходом. Этап 5 не начинался; коммит, push, тег и релиз не выполнялись.
Самостоятельная проверка этого отчёта не запускалась.

**Финальная сборка (после исправлений):**
`io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), minSdk 24, targetSdk 36,
подпись CN=Android Debug, SHA-256 сертификата
`78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`
(как в базовой сборке; версия и подпись не менялись).

- **APK:** SHA-256
  `f729f1c8ab79ce3c8138dc3da067220494a1378e3de52b240ac163ed8b35d545`
  (7 500 655 Б).
- **androidTest APK:** SHA-256
  `7ffce3222ad8687ece20a6e3339bef732b83f181267be8d58190d30196474e9e`
  (693 753 Б).
- Временная копия сборки: `/tmp/stage4c-final.qo3Npq/android` (без
  `build/`, `.gradle`, `.kotlin`, `.idea`, `keystore.properties`,
  `local.properties`, ключей). Предыдущий первичный APK этапа 4
  `34c62852...` и его протоколы сохранены как история.

## 1. Таблица двух замечаний

| # | Замечание | Причина в коде | Исправление | Проверки | Статус |
|---|---|---|---|---|---|
| 1 | Режим «До конца фильма/серии» не снимался после окончания фильма: `onMainEndedMessage()` выходил при `kind == "films"` до проверки таймера | Ранний `if (kind == "films") return` в `MainActivity.onMainEndedMessage()`; для фильма ключ завершения требовал season/episode | Убран ранний выход для фильмов; добавлена классификация `AutoNextRules.isEpisodicEnded` по разделу пути и подтверждённой активной серии в DOM (не по названию карточки), `nonEpisodicEndedKey`; для неэпизодического основного видео таймер/индикатор очищаются, показывается «Таймер сна: просмотр завершён», видео остаётся завершённым, автопереход не выполняется; сохранение прогресса фильма через существующий `progress`/`ended` не изменено; `handledEndedKey`/`endedProcessingKey` и `mainVideo` не дают повторному/запоздалому `ended` и трейлеру менять состояние | `filmSleepTimerEndClearsOnMainEndedAndDuplicateIsIgnored`, `trailerEndedDoesNotClearFilmSleepTimer`, `featureLengthDocumentaryWithoutEpisodesClearsEndTimer` (TV API 31, touch API 30, API 28); JVM `nonEpisodicClassificationAndConfirmedFinishedRecord`; live фильм «Матрица» на f729... touch | **исправлено и проверено** (live фильм + инструментальные/стенд) |
| 2 | `PlaybackTracker.onProgress()` мог вернуть `null` без исключения, а обработчик завершения считал это успешным сохранением и запускал автопереход | В `onMainEndedMessage()` успехом считался любой успешный `runCatching` без проверки записи; не проверялись идентичность/`finished` и актуальность после async-сохранения | Введена `AutoNextRules.isConfirmedFinishedRecord(record, kind, path, season, episode)`: запись обязательна, совпадают материал/путь/сезон/серия и `finished=true`. При `resumeEnabled=true` `null`/несовпадение → сообщение `auto_next_save_failed`, исключение БД → `library_db_error`, `saveFailed=true`, переход не выполняется, старая запись не удаляется (транзакция/откат `LibraryStore`). При `resumeEnabled=false` сохранение и история не создаются, переход разрешён. После асинхронного сохранения перепроверяются `pageToken`, путь, `pageHadError`, `endedProcessingKey`, `currentPlaybackIdentityKey` и таймер/приоритет; запоздалый результат прежней серии не запускает переход | `autoNextStopsWhenSaveReturnsNullAndPreservesRecord` (через реальный `MainActivity.onMainEndedMessage`, не только `AutoNextRules.decide`), `autoNextStopsWhenSaveThrowsAndPreservesOldRecord`, `autoNextWorksWithoutHistoryWhenResumeDisabled`, `lateSaveResultOfPreviousEpisodeDoesNotStartTransition` на трёх профилях; существующий `autoNextEpisodeSwitchesOnce...` (подтверждённая запись → один переход); JVM `nonEpisodicClassificationAndConfirmedFinishedRecord`; live подтверждённый переход и live `resumeEnabled=false` на f729... touch | **исправлено и проверено** (live/инстр.; недоступный перевод — только стенд) |

## 2. Исправление 1: фильм и «До конца фильма/серии»

### Код

- `AutoNextRules.kt`: `isEpisodicEnded(kind, season, episode, jsEpisodic)` —
  эпизодическим считается только не-`films` раздел с подтверждёнными
  `season`/`episode` из DOM и `episodic=true`; полнометражные `cartoons`/
  `animation`/`documentaries` без активной серии также неэпизодические.
  `nonEpisodicEndedKey(path, translator)` формирует ключ
  `<path>|#main|<translator>` для дедупликации завершения фильма.
- `tvkeys.js`: `mainEndedData()` добавляет `episodic = !!currentEpisodeInfo()`;
  `mainEnded` по-прежнему отправляется только для `ended` текущего основного
  `<video>` (`mainVideoElement()`), трейлер/постороннее видео отсекаются
  `isMainVideoTarget`.
- `MainActivity.onMainEndedMessage()`: проверяет `ended` и `mainVideo`, делит
  обработку на эпизодическую и неэпизодическую; для фильма/полнометражной
  страницы вызывает `completeMainEnded` с `nextTarget=null` и тем же снимком
  таймера/таймерным приоритетом. В режиме «До конца» `STOP_TIMER` очищает
  `sleep_timer_*`, останавливает тик, обновляет badge (скрывает), показывает
  `sleep_timer_end_stopped` и отменяет оверлей сайта; автоперехода нет.
  Повторное/запоздалое событие отсекается `handledEndedKey`/
  `endedProcessingKey`. Существующий путь сохранения прогресса фильма
  (`progress`/`ended` → `onProgressMessage` → `PlaybackTracker`) не тронут.

### Проверки

- **Инструментально (TV API 31, touch API 30, API 28):**
  `filmSleepTimerEndClearsOnMainEndedAndDuplicateIsIgnored` — таймер «До конца»
  на `films`-странице без серий с включёнными обоими автопереходами: после
  `ended` таймер/настройки и badge очищены, видео `ended/paused`, запись фильма
  `finished`, переходов/кликов нет; повторный `ended` и запоздалая доставка
  `mainEnded` тому же обработчику не снимают новый таймер и не меняют
  состояние. `trailerEndedDoesNotClearFilmSleepTimer` — `ended` трейлера не
  снимает таймер фильма, затем `ended` основного видео снимает.
  `featureLengthDocumentaryWithoutEpisodesClearsEndTimer` — полнометражная
  страница `/documentaries/` без серий также снимает таймер. В
  `Stage4WebViewInstrumentedTest` проверено `episodic=true` у `mainEnded`
  сериала; прежние проверки игнорирования трейлера/постороннего видео остаются.
- **JVM:** `nonEpisodicClassificationAndConfirmedFinishedRecord` — `films`
  всегда неэпизодический; `cartoons`/`animation`/`documentaries` без серии
  неэпизодические; `series`/`documentaries` с активной серией эпизодические;
  проверка невалидных ID.
- **Live на финальном APK f729... (touch API 30, живой сайт):** фильм
  «Матрица», таймер установлен через UI (Меню → «Плеер» → «Таймер сна» →
  «До конца фильма/серии»); badge «Таймер: до конца»; после `ended` основного
  видео (seek к концу, duration 8201.652 c) — `paused=true, ended=true`, badge
  скрыт, сообщение «Таймер сна: просмотр завершён», prefs без ключей таймера,
  history: `card:films:id:981 || time=8201 duration=8201 finished=1 translator=56`,
  автоперехода нет. Снимки:
  `STAGE-4-EVIDENCE/screenshots/closure-touch-film-timer-end-badge.png` и
  `closure-touch-film-timer-end-after.png`; протокол
  `STAGE-4-EVIDENCE/protocols/closure-live.txt` (раздел A). Live-часть T88
  выполнена на фильме; live-прогон на других полнометражных разделах
  (`cartoons`/`animation`/`documentaries`) не выполнялся — они покрыты
  инструментальным тестом `documentaries` и JVM-классификацией.

## 3. Исправление 2: подтверждение сохранения перед автопереходом

### Код

- `AutoNextRules.isConfirmedFinishedRecord(...)` проверяет наличие записи,
  совпадение `kind`/`path`, нормализованных сезона/серии и `finished=true`;
  `null`, чужая запись, незавершённая запись — не успех.
- `MainActivity.onMainEndedMessage()` в `libraryExecutor` получает результат
  `PlaybackTracker.onProgress` (только при `resumeEnabled=true`) и сохраняет
  `saveRecord`/`saveError`. При `resumeEnabled=true`: `null`/несовпадение →
  Toast `auto_next_save_failed`; исключение → `libraryDbErrorShown` +
  `library_db_error`; в обоих случаях `saveFailed=true` → `AutoNextRules.decide`
  возвращает `STOP_SAVE_FAILED`, переход не запускается, существующая запись
  остаётся (транзакция `LibraryStore` откатывается). При `resumeEnabled=false`
  `PlaybackTracker` не вызывается, `confirmed=true` (сохранение не требуется),
  история/карточки не создаются, переход может выполниться.
- После сохранения (в `menuHandler.post` и повторно в `completeMainEnded`)
  проверяются `pageToken`, текущий путь, `pageHadError`,
  `endedProcessingKey == endedKey`, `currentPlaybackIdentityKey == endedKey`;
  в `completeMainEnded` заново читается состояние таймера и учитываются
  истёкший дедлайн/недавний sleep-stop. `updatePlaybackIdentity` при смене
  серии/перевода вне автоперехода сбрасывает устаревший `endedProcessingKey`.
  Поэтому запоздалый результат сохранения прежней серии не запускает переход.
  Приоритет таймера (`STOP_TIMER` раньше `STOP_SAVE_FAILED`), дедупликация
  `ended` и ручные «Следующая/Предыдущая» сохранены.

### Проверки

Все четыре обязательных случая и дополнительный late-save прогонялись через
реальный обработчик `MainActivity` (`onMainEndedMessage`/WebBridge), на всех
трёх профилях (TV API 31, touch API 30, API 28):

| Случай | Тест | Фактический результат |
|---|---|---|
| Подтверждённая `finished`-запись → один переход | существующий `autoNextEpisodeSwitchesOncePreservesTranslatorAndCreatesEpisodeHistory` (+ live T94) | S01E01 finished с kind/path/season/episode; ровно 1 клик, S01E02 активна, перевод 56 сохранён, playing; повторных кликов нет; отдельная запись S01E02 только после прогресса |
| `null` при `resumeEnabled=true` → перехода нет | `autoNextStopsWhenSaveReturnsNullAndPreservesRecord` (ended с `time=0`, `PlaybackTracker.onProgress → null`, вызов через реальный обработчик) | 0 кликов, active осталась S01E01; старая запись S01E01 `time=100 finished=0` сохранена; S01E02 в истории отсутствует |
| Ошибка сохранения → перехода нет, старая запись цела | `autoNextStopsWhenSaveThrowsAndPreservesOldRecord` (SQLite-триггер `RAISE(ABORT)` на `history` UPDATE/INSERT) | `libraryDbErrorShown=true`, 0 кликов, active S01E01; старая запись S01E01 `time=100 finished=0` не изменена; S01E02 отсутствует |
| `resumeEnabled=false` → переход возможен без истории | `autoNextWorksWithoutHistoryWhenResumeDisabled` (+ live) | S01E01→S01E02, перевод 56 сохранён, playing; `history` и `cards` пусты (0 записей), включая последующий progress S01E02; live также history=0/cards=0 |
| Запоздалый результат сохранения прежней серии | `lateSaveResultOfPreviousEpisodeDoesNotStartTransition` (блокировка `libraryExecutor`, ручное переключение на S01E02, затем освобождение) | запись S01E01 сохранилась finished, но переход не запущен: кликов 1 (только ручной), active S01E02, `autoNextInFlight=false`, `handledEndedKey=null`, S01E03 отсутствует |
| Приоритет таймера и S01E01→S01E02 | `timerEndOfItemBlocksAutoNextAndClearsTimer`, `autoNextEpisodeSwitchesOnce...` + live f729... | таймер «До конца» оставляет S01E02/S01E01 активной, автоперехода нет; обычный переход S01E01→S01E02 остаётся ровно один |

Live T94 на f729... touch (`closure-live.txt`): подтверждённый переход
S01E01→S01E02 (S01E01 `finished=1 time=3486 duration=3486 translator=565`,
S01E02 playing, перевод TVShows сохранён, overlay=false); `resumeEnabled=false`
— переход S01E02 с `history=0` и `cards=0`. Недоступный/premium перевод на
живом сайте без входа не воспроизводился — для него остаётся только стенд
`translator_changed` (старая позиция не применяется). Случаи `null`,
несовпадение идентичности, исключение БД и запоздалый результат проверены
инструментально, не выдаются за live.

## 4. Результаты T88/T94 и регрессии

| ID | Профиль/метод | Ожидаемый результат | Фактический результат | Статус |
|---|---|---|---|---|
| T88 | Live touch API 30 (`Stage4C_Touch_API30`, Android 11, WebView 91) на APK f729...: фильм «Матрица», таймер «До конца» через UI, ended основного видео; инстр. TV API 31 / touch API 30 / API 28: film/trailer/documentary; стенд Stage4WebView | Таймер и индикатор сняты, сообщение, видео завершено, автоперехода нет; финальный прогресс фильма сохранён; повторный/запоздалый ended и трейлер состояние не меняют | Live: `paused=true, ended=true`, badge скрыт, сообщение «Таймер сна: просмотр завершён», prefs таймера очищены, history фильма finished=1 8201/8201 translator=56, перехода нет; инстр.: film/trailer/documentary проходят на трёх профилях; стенд: `mainEnded` только основного видео, `episodic=true` у сериала | **пройдено** (live фильм f729... + инстр. TV/touch/API28; live других полнометражных разделов не было — покрыто инстр./JVM) |
| T94 | Live touch API 30 на f729...: подтверждённый переход S01E01→S01E02; live `resumeEnabled=false`; инстр. TV/touch/API28: 4 новых случая + late-save + confirmed; стенд `translator_changed`; JVM isConfirmedFinishedRecord | Переход только после подтверждённой finished-записи; `null`/несовпадение/ошибка БД → нет перехода, сообщение, старая запись цела; `resumeEnabled=false` → переход без истории; перевод сохранён; недоступный перевод — безопасный отказ | Live confirmed: S01E01 finished=1 3486/3486 translator=565, S01E02 playing TVShows, overlay=false, без дубля; live resume off: S01E02, history=0/cards=0; инстр. null/error/resume-off/late/confirmed проходят на трёх профилях; стенд `translator_changed`; живой недоступный перевод не найден | **пройдено live/инстр.; недоступный перевод — только стенд** |
| T90/T93 | Инстр. все профили + live touch f729... (таймер «До конца» на S01E01 и подтверждённый S01E01→S01E02) | Один переход при подтверждённой записи; таймер побеждает; повторные/запоздавшие события безопасны | Live: таймер остановил S01E01 без перехода (active S01E01, overlay=false, ended/paused, prefs таймера очищены, auto_next_episode=true сохранён, history S01E01 finished=1); live S01E01→S01E02 ровно один; инстр. дубль/late/приоритет проходят | **пройдено** |
| T96 | Полный набор инструментальных тестов TV API 31 / touch API 30 / API 28; JVM; lint; node; git diff --check | Нет регрессий | **66/66** на каждом из трёх профилей (включая Stage4Activity 16, Stage4WebView 3, прежние классы этапов 2–3); **69 JVM** (0 сбоев); lint 0 errors/131 warnings; `node --check` OK; `git diff --check` OK | **пройдено** (TV/touch/API28 инстр.; live closure — touch) |

## 5. Сборка, тесты, устройства и хеши

- Команда: `./gradlew :app:testDebugUnitTest :app:assembleDebug
  :app:assembleDebugAndroidTest :app:lintDebug` в
  `/tmp/stage4c-final.qo3Npq/android` → `BUILD SUCCESSFUL`.
- **JVM:** 69 тестов, 0 failures/errors/skipped (12 классов; новый тест
  `PlaybackControlRulesTest.nonEpisodicClassificationAndConfirmedFinishedRecord`).
- **Инструментальные:** 66/66 на каждом профиле:
  - `Stage4C_TV_API31`: Android 12 (API 31), google-tv, arm64-v8a, 1920×1080,
    плотность 320, WebView 91.0.4472.114 — 66/66, 91.512 s;
  - `Stage4C_Touch_API30`: Android 11 (API 30), google_apis, arm64-v8a,
    800×454, плотность 240, WebView 91.0.4472.114 — 66/66, 87.673 s;
  - `Stage4C_API28`: Android 9 (API 28), google_apis, arm64-v8a, 800×454,
    плотность 240, WebView 66.0.3359.158 — 66/66, 85.54 s.
  Состав: DataPreservation 2, Example 1, LegacyResumeImporter 4, LibraryStore 8,
  MainActivityUi 9, MirrorProbe 3, SearchHistoryStore 4, SettingsStore 2,
  Stage3ErrorUi 6, Stage3WebView 5, Stage4Activity 16, Stage4WebView 3,
  WebViewJs 3.
- **Lint:** 0 errors / 131 warnings. **`node --check`:** `tvkeys.js` и
  `uifilter.js` — OK. **`git diff --check`:** OK.
- **Сборка/хеши:** APK `f729f1c8...` (7 500 655 Б), test APK `7ffce322...`
  (693 753 Б); debug-сертификат `78b334dc...`; `android/app/src/{main,test,androidTest}`
  совпадает с временной копией финальной сборки.
- Одноразовые AVD `Stage4C_TV_API31`, `Stage4C_Touch_API30`,
  `Stage4C_API28` остановлены и удалены; пользовательские AVD (`Car_BOX`,
  `KinoTestTV`, `Pixel_6`, `Television_1080p`, `WV_API28_ARM64`) не
  затрагивались.

## 6. Доказательства и ссылки

- Сборка и тесты:
  [STAGE-4-EVIDENCE/protocols/closure-build-and-tests.txt](STAGE-4-EVIDENCE/protocols/closure-build-and-tests.txt).
- Живые проверки:
  [STAGE-4-EVIDENCE/protocols/closure-live.txt](STAGE-4-EVIDENCE/protocols/closure-live.txt).
- Индекс evidence:
  [STAGE-4-EVIDENCE/README.md](STAGE-4-EVIDENCE/README.md).
- Снимки:
  [closure-touch-film-timer-end-badge.png](STAGE-4-EVIDENCE/screenshots/closure-touch-film-timer-end-badge.png),
  [closure-touch-film-timer-end-after.png](STAGE-4-EVIDENCE/screenshots/closure-touch-film-timer-end-after.png).
- Код: `android/app/src/main/java/io/github/kalesomd/hdrezka/AutoNextRules.kt`,
  `android/app/src/main/java/io/github/kalesomd/hdrezka/MainActivity.kt`,
  `android/app/src/main/assets/tvkeys.js`,
  `android/app/src/main/java/io/github/kalesomd/hdrezka/PlaybackTracker.kt`.
- Тесты: `android/app/src/androidTest/java/io/github/kalesomd/hdrezka/Stage4ActivityInstrumentedTest.kt`,
  `android/app/src/androidTest/java/io/github/kalesomd/hdrezka/Stage4WebViewInstrumentedTest.kt`,
  `android/app/src/test/java/io/github/kalesomd/hdrezka/PlaybackControlRulesTest.kt`.
- Обновлённые документы: [SPEC.md](SPEC.md), [README.md](README.md),
  [STAGE-4-REPORT.md](STAGE-4-REPORT.md).
- В evidence нет APK, полных БД, cookie/токенов, ключей/подписей и больших
  логов; использованы только гостевые/синтетические данные.

## 7. Оставшиеся ограничения (точные границы)

1. **Недоступный/premium перевод (T94):** на живом сайте без входа не найден;
   безопасный отказ при смене перевода проверен только изолированным стендом
   (`translator_changed`, старая позиция/дорожка не применяются). T80 этапа 3
   не переоценивался и остаётся частичным.
2. **T88/T94 новые краевые случаи:** `null` возврат сохранения, несовпадение
   идентичности, исключение БД, запоздалый результат сохранения, повторный/
   запоздалый `ended`, `ended` трейлера и полнометражная страница
   `documentaries` проверены инструментально/стендом на трёх профилях, не live.
   Live closure выполнен только на touch API 30 на фильме «Матрица» и сериале
   «Во все тяжкие»; TV API 31 и API 28 — инструментальные прогоны 66/66 (live
   TV/API28 этого закрытия не перепроверялись; прежние live-протоколы
   относятся к первичному APK).
3. **T53/T55/T58/T61/T62:** повторно не проверялись и не переоцениваются;
   T55 ранее live-подтверждён в доступной части, T53 — только одна live-
   комбинация, T58/T61/T62 не переоценивались.
4. **Фон/убийство процесса и системное время:** ±1 с гарантируется только для
   живого процесса (тик 500 мс); при убитом процессе проверено немедленное
   применение просроченного дедлайна при возобновлении, точность в момент
   дедлайна не заявляется. Смена системного времени проверена JVM с внедрённым
   временем; часы устройства/эмулятора не менялись. Foreground service/alarm/
   job не добавлялись.
5. **Реальные устройства/аккаунт и этап 5:** не использовались/не начинались.
   Коммит, push, тег, релиз и самостоятельная проверка отчёта не выполнялись.
