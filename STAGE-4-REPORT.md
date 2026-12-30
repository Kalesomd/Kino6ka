# STAGE-4-REPORT — таймер сна и автопереход серий

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
один `MainActivity`, один основной `WebView` + PlayerJS, существующая
SQLite-библиотека, без новых зависимостей и без изменения версии/подписи.
Коммиты, теги и релизы не создавались. Отчёт не означает приёмку владельцем;
частичные/стендовые проверки указаны явно.

**Финальный APK (после закрытия замечаний этапа 4):** SHA-256
`f729f1c8ab79ce3c8138dc3da067220494a1378e3de52b240ac163ed8b35d545`
(7 500 655 Б). **androidTest APK:** SHA-256
`7ffce3222ad8687ece20a6e3339bef732b83f181267be8d58190d30196474e9e`
(693 753 Б). Предыдущий финальный APK этапа 4 до закрытия замечаний —
`34c628524bae4d8ab7b9476fe03ac376397e28f9026c6ad796ca633cb5818baa`
(7 819 391 Б; его live-протоколы сохранены в `STAGE-4-EVIDENCE/`). Базовая
сборка этапа 3: SHA-256
`73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`.
Итоги двух исправлений и закрытия замечаний — в
[STAGE-4-CLOSURE-REPORT.md](STAGE-4-CLOSURE-REPORT.md).

## 1. Исходное состояние и фактическое поведение сайта

- **HEAD:** `028411883fab8aa7c16ee73fa84914317d55e2ba` (1.0.33/10033);
  незакоммиченные изменения этапов 2–4 и closure сохранены.
- **До изменений:** 63 JVM-теста, 45/45 инструментальных тестов на TV API 31,
  touch API 30 и API 28, lint 0 errors / 126 warnings, `node --check` OK.
  Подробно — [STAGE-4-EVIDENCE/protocols/baseline.txt](STAGE-4-EVIDENCE/protocols/baseline.txt).
- **Сайт (гостевая сессия, «Во все тяжкие» / «Матрица»):**
  - сезоны — `.b-simple_season__item[data-tab_id]`, серии —
    `.b-simple_episode__item[data-season_id][data-episode_id]` в отдельных
    списках `#simple-episodes-list-1..5`; все сезоны присутствуют в DOM,
    неактивные списки скрыты CSS; активные элементы имеют `.active/.act`;
  - переводы — `.b-translator__item[data-translator_id]`; при смене перевода
    сайт пересобирает список серий (у TVShows/Дубляжа разное число серий S5:
    63/62), поэтому источник истины — DOM текущего перевода;
  - `script.673.js` / `initCDNSeriesEvents` передаёт `CDNPlayerInfo.autoswitch=1`;
    `prepareNextEpisode()` при `finish` берёт `.next('.b-simple_episode__item')`
    **внутри списка текущего сезона**, показывает `#play-next-episode` с
    10-секундным обратным отсчётом и вызывает `sof.tv.playNextEpisode()`;
    через границу сезона (`.next()` == null) сайт сам не переходит;
  - baseline-прогон без подавления: после `ended` S01E01 сайт через ~11.8 с
    сам переключил активную серию на S01E02 (URL не изменился);
  - ручной клик по серии сайта переключает серию и пересоздаёт плеер на паузе
    (`paused=true, currentTime=0`), сохраняя перевод;
  - трейлер открывается отдельным YouTube iframe (события не всплывают в
    основной документ); реклама (franecki.net) блокируется AdBlocker;
  - при HOME WebView ставит видео на паузу (`visibilityState=hidden`), при
    возврате Activity/WebView возобновляет воспроизведение — поэтому
    истёкший таймер после возврата применяется повторно;
  - последняя серия «Во все тяжкие» в DOM — «Special» (`season_id=5`,
    `episode_id=17`, `#simple-episodes-list-5`), следующего элемента нет.
  Подробный протокол — [site-research.txt](STAGE-4-EVIDENCE/protocols/site-research.txt).

## 2. Архитектурное решение

### Таймер сна (FR-18)

- **Чистая логика:** `SleepTimerRules.kt` — пресеты `5/10/15/30/45/60/90`,
  режимы `off|minutes|end`, санитизация, абсолютный дедлайн `now + minutes*60000`,
  остаток с округлением вверх, форматирование `MM:SS`/`H:MM:SS`, проверка
  истечения и `shouldStopOnEnded`; время передаётся параметром (JVM-тесты без
  смены часов устройства).
- **Хранение:** `SettingsStore` в `hdrezka_settings`: `sleep_timer_mode`,
  `sleep_timer_minutes`, `sleep_timer_deadline_ms` (wall-clock epoch ms),
  `sleep_timer_path` (канонический путь title-страницы). Повторная установка
  атомарно заменяет все поля; `clearSleepTimer()` удаляет их. Таймер не зависит
  от `resumeEnabled`/`autoplayResume`.
- **Нативная проверка:** `MainActivity` держит `Handler`-тик каждые 500 мс
  (`SLEEP_TIMER_TICK_MS`), сравнивает `System.currentTimeMillis()` с дедлайном,
  обновляет badge (`sleep_timer_badge`: «Таймер: 5 мин · 04:50» / «Таймер: до
  конца») и при истечении очищает состояние, вызывает JS `__tvSleepStop()`,
  показывает сообщение. JS `setTimeout` не является источником истины.
- **JS-исполнение:** `__tvSleepStop()` отменяет `pendingResume`/`pendingSeek`,
  отменяет незавершённый автопереход и оверлей сайта, ставит `sleepStopPending`,
  ставит на паузу текущее основное видео (`mainVideoElement()` —
  `#cdnplayer video`/video под `#player` на title-странице) и показывает OSD.
  Пока флаг активен, автоматические `play`/`playing`/`loadedmetadata`/`canplay`
  основного видео снова ставятся на паузу; явное действие пользователя
  (`__tvMedia('play')`, жест play или выбор в меню таймера) снимает флаг.
- **UI:** пункт «Таймер сна: …» в нативном диалоге «Плеер» (меню → «Плеер»;
  доступен пультом и касанием), внутри — «Выключено», 5/10/15/30/45/60/90
  минут и «До конца фильма/серии»; режим и остаток видны в пункте меню и в
  компактном badge. Диалог списков получил запас высоты для длинных списков
  (≥5 строк) на 800×454, чтобы последние пункты были достижимы; короткие
  диалоги (<5 строк) сохранили прежний размер.
- **Завершение фильма/неэпизодической страницы:** `MainActivity.onMainEndedMessage`
  обрабатывает `ended` основного видео для фильма и сериала. Для неэпизодического
  контента (`films` всегда, а также `cartoons`/`animation`/`documentaries` без
  подтверждённой активной серии в DOM — `AutoNextRules.isEpisodicEnded`) ключ
  завершения строится без сезона/серии (`nonEpisodicEndedKey`); в режиме «До
  конца» таймер и badge очищаются, показывается «Таймер сна: просмотр завершён»,
  видео остаётся завершённым, автопереход не выполняется. Тип не выводится из
  названия карточки. Существующее сохранение прогресса фильма через
  `progress`/`ended` не изменено. Повторный/запоздалый `ended` отсекается
  `handledEndedKey`/`endedProcessingKey`; трейлер/постороннее видео не
  отправляют `mainEnded` и дополнительно проверяются флагом `mainVideo`.
- **Жизненный цикл/границы:**
  - Activity recreate: state в `SharedPreferences`, тик перезапускается,
    просроченный дедлайн применяется при появлении видео (инструментальный тест).
  - Убийство процесса/холодный запуск: дедлайн/путь сохраняются; при запуске
    на ту же карточку просроченный дедлайн применяется немедленно (инструментально
    и live на финальном APK), другой раздел/карточка сбрасывает таймер.
  - HOME/пауза: таймер не сбрасывается; пока процесс жив, тик продолжается;
    после `onResume` повторно применяется `__tvSleepStop()` с несколькими
    повторами, чтобы WebView не возобновил видео. Пока процесс убит, приложение
    не работает в фоне: точность ±1 с в момент дедлайна не заявляется,
    гарантируется немедленное применение просроченного дедлайна при возобновлении.
    Новый фоновый механизм (foreground service/alarm/job) не добавлялся.
  - Смена зеркала: тот же канонический путь → таймер сохраняется (инструментальный
    тест same-title mirror load).
  - Выход из плеера на другую страницу/карточку/главную: `onPageStarted` видит
    другой путь и отменяет таймер/убирает badge.
  - Системное время: следует wall-clock — вперёд приближает истечение, назад
    продлевает остаток (проверено JVM с внедрённым временем; системные часы
    устройства/эмулятора не менялись).
  - Права администратора, `DevicePolicyManager` и системная блокировка экрана не
    используются; затемнение не добавлялось.

### Автопереход серий (FR-19)

- **Настройки:** `SettingsStore.autoNextEpisode` и `autoNextSeason` (оба по
  умолчанию `false`), отдельные строки в подменю настроек, видимые и при
  выключенной функции «Продолжить»; не зависят от `autoplayResume`/`resumeEnabled`.
- **Чистая логика:** `AutoNextRules.kt` — безопасные ID, ключ завершения
  `path|season|episode|translator`, ключ полнометражного завершения,
  классификация эпизодического контента по разделу пути и подтверждённой
  активной серии, проверка подтверждённой finished-записи
  (`isConfirmedFinishedRecord`), разбор цели, `decide(timerStop, saveFailed,
  alreadyHandled, inFlight, autoNextEpisode, autoNextSeason, target)`.
- **JS DOM-цели:** `tvkeys.js` использует только соседние элементы серии в
  DOM-порядке сайта: следующая серия того же сезона → `kind=episode`; первая
  серия следующего сезона → `kind=season` (с проверкой, что текущая — последняя
  в сезоне, а целевая — первая в следующем); иначе цели нет. Предыдущая —
  аналогично. Никакой арифметики по номерам или склейки URL.
- **Подавление собственного автоперехода сайта:** после загрузки `tvkeys.js`
  `blockSiteAutoNext()` перехватывает `sof.tv.playNextEpisode` (no-op с
  отменой оверлея), `cancelSiteNextOverlay()` удаляет
  `#play-next-episode`/`#play-next-episode-loader`/`#player-ne-fix-styles` и
  вызывает штатный `sof.tv.cancelNextEpisode()`; `MutationObserver` следит за
  повторным появлением оверлея. Live подтверждено: при выключенном
  автопереходе после `ended` серия не меняется и оверлей не остаётся; при
  включённом — ровно один контролируемый переход.
- **Событие основного видео:** `mainEnded` отправляется только при `ended`
  текущего `mainVideoElement()` на title-странице; трейлер (iframe) и прочие
  video игнорируются; JS-дедупликация по сигнатуре завершения и сброс при новом
  `play`. В `WebBridge` добавлены сообщения `mainEnded` и `episodeTransition`;
  `onProgress` теперь всегда доставляет идентичность (даже при `resumeEnabled=false`,
  без записи прогресса).
- **Порядок обработки (MainActivity):**
  1. Проверка `pageToken`, пути/страницы, активной серии; одно завершение
     обрабатывается один раз (`endedProcessingKey`/`handledEndedKey`/in-flight).
  2. Фиксация снимка таймера на момент `ended`; сохранение финального прогресса
     через `PlaybackTracker.onProgress` **только если `resumeEnabled`**. При
     `resumeEnabled=true` успехом считается только запись текущего материала/
     сезона/серии с `finished=true` (`AutoNextRules.isConfirmedFinishedRecord`);
     `null`, несовпадение идентичности или исключение БД останавливают переход
     с понятным сообщением, существующая запись не удаляется (транзакция
     `LibraryStore`). При `resumeEnabled=false` запись не вызывается и история
     не создаётся, но переход разрешён. После асинхронного сохранения повторно
     проверяются `pageToken`, путь/ошибка страницы, `currentPlaybackIdentityKey`,
     `endedProcessingKey` и таймер — запоздалый результат прежней серии не
     запускает переход.
  3. Повторная проверка таймера (режим «До конца»/истёкший дедлайн/недавнее
     срабатывание): таймер имеет приоритет, переход не выполняется.
  4. `AutoNextRules.decide`: для того же сезона нужен `autoNextEpisode`, для
     границы сезона — отдельный `autoNextSeason`; при выключенной настройке или
     отсутствии подтверждённой цели — остановка без ошибки.
  5. Вызов JS `__tvRequestEpisodeTransition` с `requestId` и целью; JS отменяет
     `pendingSeek`/pending resume, кликает DOM-элемент через штатный обработчик
     сайта, ждёт смену активной серии и сохранение активного перевода, затем
     запускает воспроизведение; результат `episodeTransition` проверяется по
     `pageToken`/`requestId`; при `translator_changed`/ошибке/таймауте —
     сообщение, старая позиция/субтитры не применяются. Есть нативный таймаут
     ожидания результата (18 с) и JS-таймаут (12 с).
  6. Ручные «Следующая серия»/«Предыдущая серия» в меню «Плеер» вызывают тот же
     JS-переход с `mode=next|prev`, не зависят от автоперехода и таймера;
     после успеха/ошибки обновляется идентичность/история.
- **Сохранение и `resumeEnabled`:** при выключенной функции «Продолжить» новая
  логика не вызывает `PlaybackTracker` и не меняет историю; автопереход при
  этом может работать (настройки независимы), но прогресс не пишется. Новая
  серия получает отдельную запись только после собственного прогресса;
  завершённая предыдущая остаётся `finished=1`.

## 3. Матрица T84–T96

Обозначения: **live** — живой сайт/эмулятор; **stand** — изолированный
документ с управляемым `<video>`; **auto** — JVM/инструментальный тест;
**код** — анализ кода. TV = `Stage4_TV_API31` (первичный прогон) /
`Stage4C_TV_API31` (закрытие), touch = `Stage4_Touch_API30` /
`Stage4C_Touch_API30`, API28 = `Stage4_API28` / `Stage4C_API28`.

| ID | Профиль/метод | Ожидание и фактический результат | Статус |
|---|---|---|---|
| T84 | JVM `PlaybackControlRulesTest` + инструментальный `SettingsStoreInstrumentedTest` (все пресеты, дедлайн/очистка) + `Stage4ActivityInstrumentedTest` (badge/истечение) на TV/touch/API28; live touch UI (5 мин, «До конца»), TV D-pad (15 мин, «Выключено»); остальные пресеты — логика/настройки/анализ общего диалога | Ожидание: каждый пресет сохраняет верный absolute deadline, badge показывает режим/остаток, повторная установка заменяет, «Выключено» отменяет. Факт: все 7 пресетов и «До конца» проходят JVM/инструментально; на touch badge «5 мин · 04:50» и «до конца»; на TV badge «15 мин · 15:00», затем «Выключено» очистило prefs/badge (снимки touch-timer-5min-badge, tv-timer-badge-15min, tv-timer-off); отдельные live-установки 10/30/45/60/90 не кликались (единый список диалога) | **пройдено** (все пресеты — JVM/инстр.; live — 5/15/end/off) |
| T85 | Live touch (5-минутный пресет с реальным отсчётом, Матрица, b919; финальный APK — «До конца»), инструментальные `timerDeadlinePausesMainVideoBadgeVisibleAndClears` на всех профилях | Ожидание: по истечении основное видео на паузе, следующая серия не открыта, badge/таймер сняты. Факт: реальный 5-минутный отсчёт → paused=true на 390.68 c, badge исчез, prefs очищены; финальный APK timer-end → paused/ended, S01E02 не сменилась на S01E03; инстр. тест проверяет pause и повторную блокировку auto-play | **пройдено** (live touch + auto TV/touch/API28) |
| T86 | Инструментальный `timerExpiresWhileStoppedAndReappliesAfterResume` (пауза + Activity CREATED/HOME + RESUMED) на всех профилях; live touch HOME: timeout в фоне, возврат через 32 c (ускоренный тестовый дедлайн), видео осталось paused=true, sleepPending=true | Ожидание: дедлайн не продлевается на паузе/HOME, после возврата истёкший таймер применён и видео не возобновляется. Факт: инструментально и live подтверждено; заявленная точность ±1 с относится только к живому процессу (тик 500 мс), убитый процесс — T87 | **пройдено** (live touch + auto TV/touch/API28; граница фонового процесса указана) |
| T87 | Инструментальные `activityRecreatePreservesDeadlineAndBadgeUntilExpiry`, `expiredDeadlineIsAppliedWhenTitlePageLoads`, `timerSurvivesSameTitleMirrorLoadAndClearsOnOtherPage` на всех профилях; live touch холодный запуск с просроченным дедлайном на финальном APK; JVM `PlaybackControlRulesTest.sleepTimerPresetsDeadlinesRemainingAndWallClockJumps` (перевод времени вперёд/назад); код `System.currentTimeMillis` | Ожидание: recreate/холодный запуск на тот же путь сохраняют дедлайн и применяют просрочку; смена зеркала с тем же путём сохраняет таймер, другой путь сбрасывает; системное время следует wall-clock. Факт: recreate сохранил deadline/badge до истечения; холодный запуск очистил просроченный timer и оставил видео paused/sleepPending; mirror same path сохранил deadline, другой путь сбросил; системное время — JVM-тест с внедрённым временем, часы устройства не менялись (live-перевод часов не выполнялся) | **пройдено** (recreate/холодный запуск/зеркало — инстр.+live; системное время — JVM/код, без live-смены часов) |
| T88 | Live touch: (a) серия S01E02 при autoNextEpisode=true на 34c62852...; (b) фильм «Матрица» на финальном f729f1c8...: меню «Плеер» → «Таймер сна» → «До конца», autoNextEpisode/autoNextSeason=true, ended основного видео; инстр. `timerEndOfItemBlocksAutoNextAndClearsTimer`, `filmSleepTimerEndClearsOnMainEndedAndDuplicateIsIgnored`, `trailerEndedDoesNotClearFilmSleepTimer`, `featureLengthDocumentaryWithoutEpisodesClearsEndTimer` на всех профилях; стенд `mainEndedIsMainOnly...` | Ожидание: после завершения основного видео автопереход не выполнен, таймер/индикатор сняты, показано сообщение; у фильма сохранён финальный прогресс; повторный/запоздалый ended и ended трейлера состояние/таймер не меняют. Факт: live серия — active S01E02, overlay=false, paused/ended, сообщение, prefs очищены; live фильм — paused/ended, badge снят/сообщение «Таймер сна: просмотр завершён», prefs без ключей таймера, history фильма finished=1 8201/8201 translator=56, перехода нет (снимки closure-touch-film-timer-end-badge/-after), снимки touch-timer-end-badge-final/-after-final; инструментально подтверждены фильм `films`, полнометражный `documentaries` без серии, повторный/запоздалый ended и ended трейлера | **пройдено** (live фильм + live серия на финальном APK + auto/стенд TV/touch/API28) |
| T89 | Live baseline/default и финальный APK (autoNextEpisode=false): ended S01E01; инструментальный `autoNextDisabledByDefaultSavesFinishedWithoutSwitch` на всех профилях; stand `mainEndedIsMainOnly...` | Ожидание: следующая серия не открывается, прогресс сохраняется (resumeEnabled=true). Факт: live после ended S01E01 осталась активной, paused/ended, overlay=false >15 c; инстр. тест: finished-запись S01E01 создана, S01E02 нет, кликов 0; stand: site playNextEpisode подавлен | **пройдено** (live touch + auto/stand TV/touch/API28) |
| T90 | Live финальный APK touch: seek к концу S01E01, autoNextEpisode=true → ровно один переход на S01E02, перевод TVShows, playing; инстр. `autoNextEpisodeSwitchesOnce...`, `lateSaveResultOfPreviousEpisodeDoesNotStartTransition` на всех профилях; stand `episodeOrder...`/дедуп | Ожидание: один переход без дубля/перескока, финальный прогресс, перевод сохранён; запоздалый результат прежней серии не запускает переход. Факт: live — S01E02, overlay=false, S01E01 finished=1 3486/3486 translator=565; инстр. — 1 клик, S01E01 finished, отдельная запись S01E02 time=120 unfinished translator=56, повторных кликов нет; late-save тест подтверждает отсутствие перехода после ручного переключения; stand — S01E01→E02→E03, дубль ended не создаёт второй переход | **пройдено** (live touch + auto/стенд TV/touch/API28) |
| T91 | Инструментальный `seasonBoundaryRequiresSeparateSetting` на всех профилях (S01E03, autoNextEpisode=true, autoNextSeason=false → 0 переходов; затем autoNextSeason=true + startOver → S02E01); stand `nextEpisode.kind=season`; JVM `AutoNextRules` | Ожидание: граница сезона управляется только отдельной настройкой. Факт: при выключенной сезонной настройке перехода нет, при включённой — один переход на первую серию S2; перевод сохраняется. Живое проигрывание до конца сезона на сайте отдельным прогоном не выполнялось | **пройдено на стенде/инструментально** (live-граница сезона не проигрывалась — ограничение) |
| T92 | Stand `episodeOrder...` (последняя серия последнего сезона: next=null, запрос перехода → `no_target`), инстр. тесты с финальной серией fixture; live DOM: последний элемент «Special» S5E17 без nextElementSibling; JVM `AutoNextRules` | Ожидание: конец последнего сезона/нет подтверждённой серии — остановка без ошибки, без угадывания. Факт: стенд/инстр. — перехода нет; live DOM подтверждает отсутствие следующего элемента и не угадывается по номеру/URL. Живое завершение последней серии S5E17 не проигрывалось | **пройдено: стенд/инстр./live DOM** (живое ended последней серии не выполнялось) |
| T93 | Инстр. `timerEndOfItem...`, `autoNextEpisode...`, `lateSaveResult...`; live финальный APK f729 touch: autoNextEpisode=true + таймер «До конца» на серии S01E01 и отдельно на фильме; live серия S01E02 с таймером; stand `mainEndedIsMainOnly...` (повторный ended/новый play/смена перевода); код pageToken/отмена | Ожидание: таймер побеждает при одновременном ended; повторный ended/запоздалые события не дают второй переход. Факт: live f729 — таймер остановил S01E01 (осталась S01E01, overlay=false, ended/paused, prefs таймера очищены, auto_next_episode=true сохранён, history finished=1) и фильм; ранее live S01E02; инстр./стенд: повторный ended до нового play игнорируется, после нового play учитывается снова; переход отменяется при sleep stop/смене страницы/ошибке; `requestId`/identity guard защищают от запоздалого результата | **пройдено** (live финальный APK + auto/стенд) |
| T94 | Live финальный APK f729 touch: подтверждённый переход S01E01→S01E02 (S01E01 finished=3486/3486 translator=565, S01E02 playing, перевод сохранён); live `resumeEnabled=false` (переход S01E01→S01E02 без записей history=0/cards=0); live T55 ранее; инстр. `autoNextEpisode...` (finished S01E01, отдельная S01E02), `autoNextStopsWhenSaveReturnsNullAndPreservesRecord`, `autoNextStopsWhenSaveThrowsAndPreservesOldRecord`, `autoNextWorksWithoutHistoryWhenResumeDisabled`, `lateSaveResult...` на всех профилях; стенд `translator_changed`; JVM `isConfirmedFinishedRecord` | Ожидание: финальный прогресс/идентичность серии сохранены, перевод сохранён; переход только после подтверждённой finished-записи текущего материала/сезона/серии; при null/несовпадении/ошибке БД перехода нет, старая запись сохранена, показано сообщение; `resumeEnabled=false` не пишет прогресс/историю, но переходит; при недоступном переводе — сообщение и нет переноса старой позиции. Факт: live подтверждены подтверждённый переход и resumeEnabled=false без истории; инструментально через реальный обработчик MainActivity подтверждены null (ended time=0 → нет перехода, запись S01E01 time=100 finished=0 сохранена), ошибка БД (SQLite trigger RAISE(ABORT) → libraryDbErrorShown, нет перехода, старая запись сохранена), resumeEnabled=false (переход без history/cards), запоздалый результат сохранения; стенд `translator_changed`; живой недоступный перевод без входа не найден | **пройдено live/инстр.; недоступный перевод — только стенд** (живой ответ сайта не получен) |
| T95 | Live TV D-pad: ручные «Следующая/Предыдущая» S01E01↔S01E02 с сохранением TVShows; live touch: трейлер — отдельный YouTube iframe; stand `mainEndedIsMainOnly...` (ended трейлера/постороннего video игнорируется); код Back/смена страницы отменяют переход | Ожидание: ручные действия работают независимо от auto-next/таймера; трейлер/реклама/Back не запускают ошибочный переход. Факт: ручные live на TV работают; трейлер live — отдельный iframe; стенд подтверждает игнор ended трейлера; реклама в приложении блокируется AdBlocker, живые рекламные события не наблюдались; Back/навигация отменяют pending-переход по pageToken (код) | **пройдено** (ручные live TV; трейлер/реклама — stand/анализ; живой рекламный ролик не воспроизводился) |
| T96 | Полный набор 66/66 инструментальных тестов на TV API 31, touch API 30, API 28 (включая все тесты этапов 2–3 и новые, после закрытия замечаний); live touch/TV ключевые экраны (главная, поиск/каталог из регрессии, карточка/плеер, настройки, зеркало/ошибки — существующие и новые) | Ожидание: регрессии поиска/библиотеки/зеркал/настроек/пульта/касаний проходят; новые пункты/диалог/badge доступны пультом и пальцем. Факт: 66/66 на трёх профилях; на TV D-pad открывает настройки/меню «Плеер»/таймер/ручные серии; на touch касания открывают меню/таймер/настройки; вёрстка 800×454 и 1920×1080 без обрезки новых пунктов | **пройдено** (auto TV/touch/API28 + live TV/touch) |

## 4. Сборка, тесты и устройства

- **Финальная сборка (закрытие замечаний):** временная копия
  `/tmp/stage4c-final.qo3Npq/android` (без `build/`, `.gradle`, `.kotlin`,
  `.idea`, `keystore.properties`, `local.properties`, ключей);
  `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
  → `BUILD SUCCESSFUL`; **69 JVM-тестов** (0 failures/errors/skipped; +1 тест
  `PlaybackControlRulesTest` к 68), **lint 131 warnings / 0 errors**,
  `node --check tvkeys.js` и `uifilter.js` — OK.
- **Сравнение с базой:** версия 1.0.33/10033 и debug-подпись не менялись
  (SHA-256 сертификата
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`);
  APK `73875894...` → `34c62852...` (первичный этап 4) → `f729f1c8...`
  (закрытие замечаний); JVM 63 → 68 → 69; инструментальные 45 → 59 → 66 на
  профиль; lint 126 → 131 warnings (0 errors).
- **Инструментальные тесты (финальный f729f1c8... / test APK 7ffce322...):**
  **66/66** на `Stage4C_TV_API31` (Android 12 API 31, google-tv arm64-v8a,
  1920×1080, плотность 320, WebView 91.0.4472.114), **66/66** на
  `Stage4C_Touch_API30` (Android 11 API 30, google_apis arm64-v8a, 800×454,
  плотность 240, WebView 91.0.4472.114), **66/66** на `Stage4C_API28`
  (Android 9 API 28, google_apis arm64-v8a, 800×454, плотность 240,
  WebView 66.0.3359.158). Состав: `Stage4ActivityInstrumentedTest` 16
  (9 прежних + 7 новых), `Stage4WebViewInstrumentedTest` 3,
  `MainActivityUiTest` 9, `SettingsStoreInstrumentedTest` 2,
  `Stage3ErrorUiInstrumentedTest` 6, `Stage3WebViewInstrumentedTest` 5,
  `SearchHistoryStoreInstrumentedTest` 4, `MirrorProbeInstrumentedTest` 3,
  `LibraryStoreInstrumentedTest` 8, `LegacyResumeImporterInstrumentedTest` 4,
  `DataPreservationInstrumentedTest` 2, `WebViewJsInstrumentedTest` 3,
  `ExampleInstrumentedTest` 1.
- **Новые тесты закрытия:** `filmSleepTimerEndClearsOnMainEndedAndDuplicateIsIgnored`,
  `trailerEndedDoesNotClearFilmSleepTimer`,
  `featureLengthDocumentaryWithoutEpisodesClearsEndTimer`,
  `autoNextStopsWhenSaveReturnsNullAndPreservesRecord`,
  `autoNextStopsWhenSaveThrowsAndPreservesOldRecord`,
  `autoNextWorksWithoutHistoryWhenResumeDisabled`,
  `lateSaveResultOfPreviousEpisodeDoesNotStartTransition` (все на трёх
  профилях); JVM `nonEpisodicClassificationAndConfirmedFinishedRecord`;
  в `Stage4WebViewInstrumentedTest` добавлена проверка `episodic=true` у
  `mainEnded` сериала; прежние тесты приоритета таймера и S01E01→S01E02
  повторены и проходят.
- **Особенности профилей:** на API 28 WebView 66 не поддерживает
  `WebMessageListener`; live-сайт работает через prompt-fallback (проверено:
  cardMeta/прогресс/звёздочка, без blocked-origin), а в синтетических
  Activity-тестах из-за `about:blank` от `loadDataWithBaseURL` используется
  тестовый шим `window.tvHost`, пересылающий те же сообщения в обработчики
  `MainActivity`. На всех профилях перед финальными прогонами отключены
  системные анимации для стабильности Espresso; на API 28 также отключены
  immersive-confirm/screensaver. После re-create поиска на TV тест проверяет
  открытый диалог/поле напрямую (Espresso иногда не получает фокус корневого
  окна Activity на TV-эмуляторе сразу после recreate).
- Одноразовые AVD `Stage4C_TV_API31` / `Stage4C_Touch_API30` / `Stage4C_API28`
  использовались только для закрытия этапа 4 и удалены после прогонов;
  пользовательские AVD не затрагивались.
- Подробности — [STAGE-4-EVIDENCE/protocols/closure-build-and-tests.txt](STAGE-4-EVIDENCE/protocols/closure-build-and-tests.txt)
  (и первичная сборка — [build-and-tests.txt](STAGE-4-EVIDENCE/protocols/build-and-tests.txt)).

## 5. Доказательства

Индекс: [STAGE-4-EVIDENCE/README.md](STAGE-4-EVIDENCE/README.md).

- [baseline.txt](STAGE-4-EVIDENCE/protocols/baseline.txt)
- [build-and-tests.txt](STAGE-4-EVIDENCE/protocols/build-and-tests.txt)
- [site-research.txt](STAGE-4-EVIDENCE/protocols/site-research.txt)
- [live-auto-next-timer-end-final.txt](STAGE-4-EVIDENCE/protocols/live-auto-next-timer-end-final.txt)
- [live-timer-ui.txt](STAGE-4-EVIDENCE/protocols/live-timer-ui.txt)
- [live-t53-t55.txt](STAGE-4-EVIDENCE/protocols/live-t53-t55.txt)
- [closure-build-and-tests.txt](STAGE-4-EVIDENCE/protocols/closure-build-and-tests.txt)
- [closure-live.txt](STAGE-4-EVIDENCE/protocols/closure-live.txt)
- Снимки: [STAGE-4-EVIDENCE/screenshots/](STAGE-4-EVIDENCE/screenshots/) —
  `touch-player-menu.png`, `touch-timer-5min-badge.png`,
  `touch-timer-5min-after.png`, `touch-timer-end-badge-final.png`,
  `touch-timer-end-after-final.png`, `touch-home-after-timer.png`,
  `touch-resume-t53.png`, `touch-t55-resume-off.png`, `tv-player-dialog.png`,
  `tv-settings-auto-next.png`, `tv-timer-badge-15min.png`, `tv-timer-off.png`,
  `tv-manual-next.png`, `closure-touch-film-timer-end-badge.png`,
  `closure-touch-film-timer-end-after.png`.
- В evidence нет APK, полных БД, cookie/токенов, пользовательских запросов и
  больших логов.

## 6. Риски, ограничения и точные границы

1. **T80 этапа 3** остаётся частичным (недоступный перевод проверен
   симуляцией, живой ответ сайта не получен); **T53/T55** этапа 2 не закрыты
   повторно целиком: для T53 live подтверждена одна комбинация (Матрица, откат
   3 с), остальные откаты/серия/зеркала — существующие WebView-тесты; для T55
   live подтверждена остановка записи при активном видео и скрытие пунктов, но
   полный статус этапа 2 не переоценивается. **T58/T61/T62** не переоценивались.
2. **Недоступный перевод при автопереходе (T94):** на живом сайте без входа
   все проверенные переводы были доступны; безопасный отказ при смене
   перевода/ошибке проверен изолированным стендом (`translator_changed`,
   позиция не применяется). Живой недоступный/premium-перевод не воспроизведён.
3. **Граница сезона (T91) и конец последнего сезона (T92):** проверены
   инструментально на управляемом DOM, JVM-логикой и live DOM (последняя серия
   S5E17 «Special» без следующего элемента); живое воспроизведение до конца
   сезона/последней серии не выполнялось.
4. **Фон/убийство процесса (T86/T87):** ±1 с гарантируется только для живого
   процесса (нативный тик 500 мс); в фоне процесс может быть остановлен ОС,
   WebView может откладывать JS. Пока процесс убит, точность в момент дедлайна
   не заявляется; проверено немедленное применение просроченного дедлайна при
   возобновлении/холодном запуске. Foreground service/alarm не добавлялись.
5. **Системное время (T87):** перевод часов вперёд/назад проверен JVM-тестом с
   внедрённым временем и анализом кода; системные часы устройства/эмулятора не
   менялись.
6. **Реклама (T95):** рекламные хосты блокируются AdBlocker, поэтому живой
   рекламный ролик и его `ended` не наблюдались; фильтр основного видео и
   игнорирование постороннего/trailer video проверены стендом. Трейлер live —
   отдельный YouTube iframe.
7. **API 28:** WebView 66; live prompt-fallback проверен на реальном сайте;
   синтетические Activity-тесты используют тестовый шим транспорта (не меняя
   production origin-guard). API 24 образа в SDK нет.
8. **Проверки закрытия замечаний:** live на финальном APK f729... выполнены
   фильм «Матрица» (T88), серия «Во все тяжкие» с подтверждённым переходом
   S01E01→S01E02, `resumeEnabled=false` (переход без истории) и приоритет
   таймера «До конца» над автопереходом. Случаи T88 «повторный/запоздалый
   ended», «ended трейлера» и полнометражная страница `documentaries` без
   серий проверены инструментально на управляемом документе; случаи T94
   `null`/несовпадение идентичности/исключение БД/запоздалый результат
   сохранения — инструментально через реальный обработчик `MainActivity`
   (SQLite-триггер для ошибки), не выдаются за live. Недоступный/premium
   перевод на живом сайте без входа не воспроизведён. Системное время и
   точность при убитом процессе не менялись/не переоценивались.
9. **Реальные устройства/аккаунт:** не использовались; проверки на реальной
   Android TV-приставке/магнитоле и с реальным аккаунтом остаются на приёмку
   владельца. Коммит, push, тег, релиз и этап 5 не выполнялись.
