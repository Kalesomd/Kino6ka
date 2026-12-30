# STAGE-3-CLOSURE-REPORT — закрытие замечаний этапа 3

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
один `MainActivity`/WebView+PlayerJS, без новых зависимостей. Коммит, push, тег,
релиз и этап 4 не выполнялись. Отчёт не означает приёмку владельцем; частичные
проверки указаны явно.

## 1. Краткий перечень изменений

- **Исправлена обработка незавершённой загрузки** (`MainActivity.kt`,
  `PageErrorClassifier.kt`, `strings.xml`):
  - добавлен `PageErrorKind.INCOMPLETE_LOAD` и сообщение «Страница не завершила
    загрузку: результаты или каталог не появились.»;
  - по истечении `LOADING_VERIFY_MAX_ATTEMPTS=3` (интервал 700 мс) для
    `search_loading`/`catalog_loading` вместо `markPageVerifiedOk()` вызывается
    `onPageErrorClassified(..., INCOMPLETE_LOAD, ...)`; показывается `error_view`
    с «Повторить»/«Назад»/«Выбрать зеркало», контекстными текстами поиска/каталога
    и сохранённой проверенной целью (`failedTargetUrl` с query/фильтрами/страницей);
  - `INCOMPLETE_LOAD` не входит в `isRetryableForAutoSwitch` → автосмена зеркал не
    запускается; повторы ограничены, бесконечного ожидания нет; успешная страница,
    подтверждённая пустая выдача и проверочная страница обрабатываются отдельно;
  - появление карточек или подтверждённого маркера пустой выдачи на любой проверке
    до дедлайна даёт успех/пустую выдачу, а не ошибку.
- **Добавлены воспроизводимые тесты**: `Stage3ErrorUiInstrumentedTest`
  (`foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`,
  `lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`),
  `Stage3WebViewInstrumentedTest.classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`,
  JVM-проверка `PageErrorClassifier.isRetryableForAutoSwitch(INCOMPLETE_LOAD)==false`.
- **Выполнены живые сценарии T70, T74, T78, T80 (частично), T82** на финальном
  APK на touch API 30 и сохранены протоколы/снимки. На TV API 31 и API 28 полные
  живые сценарии T70/T74/T78/T82 **не выполнялись**: там пройдены только отдельные
  инструментальные тесты и JVM/анализ кода (точный разбор — §2.1). T80 по
  недоступному переводу остаётся частичным (см. таблицу).
- **Документация:** `SPEC.md` — FR-16 (подтверждённый отдельный сброс года/жанра
  формой «Найти лучшие», ограничения sort/filter и отсутствие третьего параметра),
  FR-17 (ошибка незавершённой загрузки и ограниченные проверки), T78 (уточнённый
  критерий); `README.md` — раздел фильтров с фактическими маршрутами сброса;
  `STAGE-3-REPORT.md` обновлён (разделы 2, 6, 8, 9) и сверен со ссылками.
- **Доказательства:** добавлены `STAGE-3-EVIDENCE/protocols/closure-*.txt`,
  `STAGE-3-EVIDENCE/screenshots/closure/*` и раздел закрытия в
  `STAGE-3-EVIDENCE/README.md`.

## 2. Таблица замечаний и статусов

| Замечание / сценарий | Что проверено и где | Статус |
|---|---|---|
| Незавершённая загрузка поиска/каталога навсегда без карточек/маркера пустой выдачи | Автотесты на TV API 31, touch API 30, API 28: ошибка через ограниченное время, контекст, кнопки «Повторить»/«Назад»/«Выбрать зеркало», сохранение `failedTargetUrl`/`currentPageUrl` с query и фильтрами/страницей, отсутствие автосмены при включённом `MIRROR_AUTO_STARTUP` + `beginStartup()`, «Повторить» открывает точную цель; тесты на поздние карточки/пустую выдачу до дедлайна; JS-классификатор loading→results/empty; протокол [closure-incomplete-load.txt](STAGE-3-EVIDENCE/protocols/closure-incomplete-load.txt) | **исправлено и закрыто** (auto TV/touch/API28 + JVM) |
| T70: поиск → карточка → Back | **Touch API 30 — полный live (финальный APK):** запрос «Matrix», 9 результатов, scrollY=382, фокус на исходной карточке после аппаратного Back, поле запроса восстановлено; снимки [closure-t70-results.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t70-results.png), [closure-t70-back.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t70-back.png), протокол [closure-t70.txt](STAGE-3-EVIDENCE/protocols/closure-t70.txt). **TV API 31 — полный live не выполнялся:** только отдельные инстр. тесты `Stage3WebViewInstrumentedTest.searchHintsRestoreIsStructuredSafeAndDoesNotStoreHtml`, `MainActivityUiTest.searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery`, `Stage3ErrorUiInstrumentedTest.pendingSearchQuerySurvivesActivityRecreate`; JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`; восстановление scroll/focus на Back — только анализ кода. **API 28 — полный live не выполнялся:** те же отдельные инстр. тесты и JVM; scroll/focus на Back — только анализ кода (подробно в §2.1) | **TV API 31: полный live не выполнялся (отд. инстр. + JVM/код); Touch API 30: полный live + инстр./JVM; API 28: полный live не выполнялся (отд. инстр. + JVM/код)** |
| T74: ручной выбор зеркала из поиска с query и из карточки; предупреждение; отсутствие автосмены от «Проверить» | **Touch API 30 — live с ограничением результата (финальная сборка, синтетическая тестовая сессия, без реального аккаунта):** «Проверить» не сменило страницу/зеркало и не показало предупреждение; ручной выбор hdrezka.fi показал предупреждение «Сменить зеркало? Вход привязан к домену…» и приложение перенесло допустимые path/query в URL WebView (`https://hdrezka.fi/search/?do=search&subaction=search&q=Matrix`; `https://hdrezka.fi/films/fiction/981-matrica-1999-latest.html`). **Ограничение:** выбранное зеркало hdrezka.fi ответило **HTTP 404** на поиск — снимок [closure-t74-search-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-search-mirror-result.png) показывает экран ошибки «Поиск. Страница не найдена (HTTP 404)…», а не результаты; снимок карточки [closure-t74-card-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-mirror-result.png) показывает пустую страницу без содержимого карточки — успешная загрузка выдачи/карточки на hdrezka.fi **не подтверждена** (внешняя недоступность страницы на зеркале, не дефект переноса адреса). Протокол [closure-t74.txt](STAGE-3-EVIDENCE/protocols/closure-t74.txt), снимки [closure-t74-warning.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-warning.png), [closure-t74-card-warning.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-warning.png), [closure-t74-card-dialog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-dialog.png), [closure-t74-search-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-search-mirror-result.png), [closure-t74-card-mirror-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-mirror-result.png). **TV API 31 — полный live не выполнялся:** отдельные инстр. `MainActivityUiTest.mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror`, стенд `MirrorProbeInstrumentedTest`; JVM `UrlPolicyTest.manualMirrorRemapPreservesSafePathAndQueryAndRejectsServiceUrls`, `MirrorManagerTest`, `MirrorProbeTest`; предупреждение при сессии и UI-поток ручного выбора — только live touch/анализ кода. **API 28 — полный live не выполнялся:** те же инстр. тесты, JVM и анализ кода (подробно в §2.1) | **TV API 31: полный live не выполнялся (отд. инстр. + JVM/код); Touch API 30: live (перенос/предупреждение; зеркало вернуло 404/пустую страницу); API 28: полный live не выполнялся (отд. инстр. + JVM/код)** |
| T78: «Популярные + Сериалы», сброс одного параметра отдельно от полного, пустой результат | **Touch API 30 — полный live (финальный APK):** `/series/?filter=popular` (активная вкладка, 36 карточек, page/2) и вкладка «Последние поступления» → `/series/?filter=last`; `/series/best/action/2024/` → штатная форма «Найти лучшие»: сброс года → `/series/best/action/` (жанр сохранён), сброс жанра → `/series/best/2024/` (год сохранён), полный сброс → `/series/best/`; пустая `/series/best/action/1910/` → сообщение с фильтрами и «Сбросить фильтры» → `/series/` (переход сброса подтверждён в предыдущем живом прогоне этапа 3; в closure снят экран пустой выдачи). Ограничение сайта (максимум 2 одновременных параметра, filter+best не сочетаются) зафиксировано в SPEC/README. Снимки [closure-t78-two-params.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-two-params.png), [closure-t78-year-reset.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-year-reset.png), [closure-t78-genre-reset-final.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-genre-reset-final.png), [closure-t78-full-reset.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-full-reset.png), [closure-t78-empty-catalog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-empty-catalog.png), [closure-t78-popular-series.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t78-popular-series.png), протокол [closure-t78.txt](STAGE-3-EVIDENCE/protocols/closure-t78.txt). **TV API 31 — полный live не выполнялся:** ранее отдельно зафиксирован только live-экран пустого каталога с фильтрами [tv-catalog-empty-filters.png](STAGE-3-EVIDENCE/screenshots/tv-catalog-empty-filters.png), не полный T78; отдельные инстр. тесты `Stage3WebViewInstrumentedTest.classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages`, `classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`, `Stage3ErrorUiInstrumentedTest.lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`, `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`; JVM `SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset`, `UrlPolicyTest.manualMirrorRemap...`; отдельный сброс года/жанра через форму сайта — live touch, на TV только анализ кода/сайта. **API 28 — полный live не выполнялся:** те же отдельные инстр. тесты и JVM; сброс через форму и Back-сохранение фильтров/фокуса — только анализ кода/сайта (подробно в §2.1) | **TV API 31: полный live не выполнялся (ранее только экран пустого каталога; отд. инстр. + JVM/код); Touch API 30: полный live + инстр./JVM; API 28: полный live не выполнялся (отд. инстр. + JVM/код)** |
| T80: Play ≤2 касаний; «Продолжить», трейлер, закладка; недоступный перевод и Back | **Touch API 30 — live (финальный APK):** Play — 2 касания (карточка → центр Play), видео реально воспроизводилось (`paused=false`, `readyState=4`, 2.15 с→33 с); «Продолжить» — 2 касания из меню, после ~54 с просмотра открылась карточка с `paused=false`, `currentTime=50.42 с` (откат 3 с от 0:53); трейлер — карточка + «Смотреть трейлер» открыл встроенное окно, X безопасно вернул на карточку; закладка — 2 касания от поиска: добавление при `paused=true` не запустило видео, нажатие звезды во время воспроизведения не изменило `paused=false` и не перехватило плеер. Протокол [closure-t80.txt](STAGE-3-EVIDENCE/protocols/closure-t80.txt), снимки [closure-t80-play-two-taps.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-play-two-taps.png), [closure-t80-favorite.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-favorite.png), [closure-t80-continue-result.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-continue-result.png), [closure-t80-trailer.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-trailer.png). **Недоступный перевод — только частично:** на проверенных доступных гостевых тайтлах все переводы переключались без ошибки; живой контент с недоступным/premium-переводом без входа не найден. Сообщение сайта «Перевод … доступен только для Premium» и безопасный Back проверены **стендовой симуляцией** штатного обработчика сайта ([closure-t80-premium-stand.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t80-premium-stand.png)), не live-ответом. Альтернативный путь «Продолжить» через экран истории (3 касания) отдельно не замерялся. **TV API 31 и API 28 — полный live не выполнялся:** только отдельные инструментальные/JVM-тесты JS карточки/возобновления и библиотеки/избранного, не покрывающие трейлер/недоступный перевод/счёт касаний live | **частично:** Touch API 30 — live Play/«Продолжить»/трейлер/закладка + стенд по переводу + partial; TV API 31 и API 28 — полный live не выполнялся (отд. инстр./JVM) |
| T82: каталог с фильтрами → ошибка сети → сеть → «Повторить» и Back | **Touch API 30 — полный live (финальный APK):** `/series/page/2/?filter=popular` (36 карточек, «Популярные», scrollY=167.33, фокус на карточке, history.length=22) → сеть отключена → клик по карточке → ошибка «Карточка. Нет подключения…» с тремя кнопками → сеть включена → «Повторить» открыл именно `https://hdrezka-home.tv/series/realtv/56029-bolshoy-pobeg-2023.html` → Back вернул `/series/page/2/?filter=popular` с 36 карточками, активным фильтром «Популярные», scrollY=167.33, исходным фокусом, history.length=23 (один переход, без about:blank/дублей); ещё один Back ушёл на предыдущую страницу, не дубликат каталога. Снимки [closure-t82-offline-error.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-offline-error.png), [closure-t82-retry-title.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-retry-title.png), [closure-t82-back-catalog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t82-back-catalog.png), протокол [closure-t82.txt](STAGE-3-EVIDENCE/protocols/closure-t82.txt). Ранее проверенный live-поиск после офлайн-ошибки и «Повторить» также открыл цель с `q=Matrix` (touch). **TV API 31 — полный live не выполнялся:** отдельные инстр. тесты `Stage3ErrorUiInstrumentedTest.httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons`, `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`, `pendingSearchQuerySurvivesActivityRecreate`, `syntheticChallengePageIsNotTreatedAsSuccess`; JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`, `SearchHistoryRulesTest.classifiesErrorsContextsAndChallengePages`; Back-сохранение прокрутки/фокуса и отсутствие дублей истории — только анализ кода. **API 28 — полный live не выполнялся:** те же отдельные инстр. тесты и JVM; Back-сценарий — только анализ кода (подробно в §2.1) | **TV API 31: полный live не выполнялся (отд. инстр. + JVM/код); Touch API 30: полный live + инстр./JVM; API 28: полный live не выполнялся (отд. инстр. + JVM/код)** |
| Актуализация SPEC/README/отчёта и ссылок | SPEC FR-16/FR-17/T78 и §10.3, README фильтры/зеркала/Premium, STAGE-3-REPORT §1/§6.1/§8/§9 и матрица, STAGE-3-CLOSURE-REPORT §2.1/§6, STAGE-3-EVIDENCE README; все ссылки и упоминания файлов проверены | **выполнено** |

### 2.1. Точное покрытие T70/T74/T78/T82 по профилям

Полные живые сценарии T70/T74/T78/T82 выполнены **только на touch API 30**
(`Stage3C_Touch_API30`, протоколы `closure-t70.txt`, `closure-t74.txt`,
`closure-t78.txt`, `closure-t82.txt`). На TV API 31 (`Stage3C_TV_API31`) и API 28
(`Stage3C_API28`) полные сценарии **не выполнялись** и не считаются пройденными.

| Сценарий / профиль | Полный live | Отдельные инструментальные тесты | Только JVM / анализ кода |
|---|---|---|---|
| T70 / Touch API 30 | Да — `closure-t70.txt` (запрос, 9 результатов, scrollY=382, фокус на карточке после Back) | `Stage3WebViewInstrumentedTest.searchHintsRestoreIsStructuredSafeAndDoesNotStoreHtml`; `MainActivityUiTest.searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery`; `Stage3ErrorUiInstrumentedTest.pendingSearchQuerySurvivesActivityRecreate` | JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute` (дополнительно к live) |
| T70 / TV API 31 | **Нет** | Те же три отдельных теста (подсказки; черновик после recreate; ожидающий запрос после recreate) | JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`; восстановление scroll/focus на Back (`tvkeys.js saveState/restoreState`, `MainActivity`) — только анализ кода |
| T70 / API 28 | **Нет** | Те же три отдельных теста | JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`; scroll/focus на Back — только анализ кода |
| T74 / Touch API 30 | Да, с ограничением: перенос path/query в URL WebView и предупреждение при тестовой сессии; hdrezka.fi ответил HTTP 404 на поиск, снимок карточки пустой (успешная загрузка не подтверждена) | `MainActivityUiTest.mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror`; `MirrorProbeInstrumentedTest` (3 теста стенда проверки/редиректов/таймаута/не-HTTPS/отмены) | JVM `UrlPolicyTest.manualMirrorRemapPreservesSafePathAndQueryAndRejectsServiceUrls`, `MirrorManagerTest` (автосмена ≤2, выключена при входе/ask/после успеха), `MirrorProbeTest`; предупреждение/UI-выбор дополнительно live touch + анализ кода |
| T74 / TV API 31 | **Нет** (ручной выбор с сессией/предупреждением на TV не проверялся; live-диагностика зеркал T72/T73 — другая функция) | `mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror`; `MirrorProbeInstrumentedTest` | JVM `UrlPolicyTest.manualMirrorRemap...`, `MirrorManagerTest`, `MirrorProbeTest`; предупреждение при активной сессии и UI-поток ручного выбора — только анализ кода |
| T74 / API 28 | **Нет** | Те же отдельные инстр. тесты | Те же JVM; предупреждение/ручной выбор UI — только анализ кода |
| T78 / Touch API 30 | Да — `closure-t78.txt` (popular+series, filter=last, сброс года/жанра по отдельности, полный сброс, пустая выдача; переход сброса на `/series/` — в предыдущем живом прогоне) | `Stage3WebViewInstrumentedTest.classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages`; `classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`; `Stage3ErrorUiInstrumentedTest.lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError`; `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget` | JVM `SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset` (маршруты, отклонение filter+best, resetUrl), `UrlPolicyTest.manualMirrorRemap...` (каталог с page/filter) |
| T78 / TV API 31 | **Нет**; ранее отдельно зафиксирован только live-экран пустого каталога с фильтрами (`tv-catalog-empty-filters.png`), не полный T78 | `classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages`; `classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear`; `lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError` (синтетический каталог → `empty_view` с «Сериалы · 2024»); `foreverLoading...` (фильтры/Retry `/series/best/action/2024/page/2/`) | JVM `SearchHistoryRulesTest.parsesRealCatalogRoutesAndBuildsSafeReset`, `UrlPolicyTest.manualMirrorRemap...`; сброс одного параметра через форму «Найти лучшие» — live touch, на TV только анализ кода/сайта; Back-сохранение фильтров/фокуса — анализ кода |
| T78 / API 28 | **Нет** | Те же четыре отдельных инстр. теста | Те же JVM; сброс через форму и Back-сохранение — только анализ кода/сайта (live только touch) |
| T82 / Touch API 30 | Да — `closure-t82.txt` (каталог с фильтрами → офлайн → ошибка → сеть → Retry точной карточки → Back с фильтром/scrollY/фокусом и history.length 22→23 без дублей) | `Stage3ErrorUiInstrumentedTest.httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons`; `foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget`; `pendingSearchQuerySurvivesActivityRecreate`; `syntheticChallengePageIsNotTreatedAsSuccess` | JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`, `SearchHistoryRulesTest.classifiesErrorsContextsAndChallengePages` (дополнительно к live) |
| T82 / TV API 31 | **Нет** | `httpErrorsAndTimeout...` (синтетические 403/503/404/timeout/TLS/DNS, Retry поиска с `q=test`); `foreverLoading...` (сохранение цели с query и каталогом `/series/best/action/2024/page/2/`, Retry точной цели, без автосмены); `pendingSearchQuerySurvivesActivityRecreate`; `syntheticChallengePageIsNotTreatedAsSuccess` | JVM `UrlPolicyTest.searchRoutesKeepQueryAndNeverBecomeLastRoute`, `SearchHistoryRulesTest.classifiesErrorsContextsAndChallengePages`; Back-сохранение прокрутки/фокуса и отсутствие дублей истории — только анализ кода `MainActivity`/`tvkeys.js` |
| T82 / API 28 | **Нет** | Те же четыре отдельных инстр. теста | Те же JVM; Back-сценарий — только анализ кода (инстр./live полного сценария на API 28 нет) |

## 3. Результаты сборки и тестов

- Финальная временная копия: `/tmp/stage3-closure-final2.xbqWw2/android` (без
  `build/`, `.gradle`, `keystore.properties`, `local.properties`, ключей).
- Команда: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`
  → `BUILD SUCCESSFUL`.
- Версия: 1.0.33 / 10033; debug-подпись `CN=Android Debug`, SHA-256 сертификата
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
- **Финальный APK:** SHA-256
  `73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`
  (7 464 143 Б).
- **androidTest APK:** SHA-256
  `d577185060022ef53227724244883821d7672f08220822bdf9350227d57df6c7`
  (667 153 Б).
- **JVM-тесты:** 63 (0 failures/errors/skipped).
- **Инструментальные тесты:** **45/45** на `Stage3C_TV_API31` (1920×1080,
  Android TV 12, WebView 91), **45/45** на `Stage3C_Touch_API30` (800×454,
  Android 11, WebView 91), **45/45** на `Stage3C_API28` (800×454, Android 9,
  WebView 66.0.3359.158; образ API 24 отсутствует). Одноразовые AVD остановлены
  и удалены; пользовательские AVD не затрагивались.
- **Lint:** 0 errors, 126 warnings. **`node --check`** для `tvkeys.js` и
  `uifilter.js` — OK.
- Живые сценарии выполнены на touch API 30 на экземпляре с тем же SHA-256 APK
  `73875894...` (рабочая копия имела идентичный shasum APK); на TV API 31 и
  API 28 полные живые сценарии не выполнялись; протокол
  [closure-build-and-tests.txt](STAGE-3-EVIDENCE/protocols/closure-build-and-tests.txt).

## 4. Ссылки на доказательства

- Обновлённый индекс: [STAGE-3-EVIDENCE/README.md](STAGE-3-EVIDENCE/README.md).
- Протоколы закрытия:
  [closure-build-and-tests.txt](STAGE-3-EVIDENCE/protocols/closure-build-and-tests.txt),
  [closure-incomplete-load.txt](STAGE-3-EVIDENCE/protocols/closure-incomplete-load.txt),
  [closure-t70.txt](STAGE-3-EVIDENCE/protocols/closure-t70.txt),
  [closure-t74.txt](STAGE-3-EVIDENCE/protocols/closure-t74.txt),
  [closure-t78.txt](STAGE-3-EVIDENCE/protocols/closure-t78.txt),
  [closure-t80.txt](STAGE-3-EVIDENCE/protocols/closure-t80.txt),
  [closure-t82.txt](STAGE-3-EVIDENCE/protocols/closure-t82.txt).
- Снимки закрытия: [STAGE-3-EVIDENCE/screenshots/closure/](STAGE-3-EVIDENCE/screenshots/closure/)
  (T70/T74/T78/T80/T82; без cookie/токенов/полных БД/APK).
- Обновлённый основной отчёт: [STAGE-3-REPORT.md](STAGE-3-REPORT.md) (разделы 2, 6, 8, 9).

## 5. Открытые ограничения и точные границы

1. **T80 — недоступный перевод:** живой ответ сайта об ошибке/premium-переводе без
   входа/Premium не воспроизведён; проверено только отображение исходного сообщения
   сайта и безопасный Back через стендовую симуляцию штатного обработчика сайта.
   Путь «Продолжить» через экран истории (3 касания) отдельно не замерялся; измерен
   путь через боковое меню (2 касания). Play/«Продолжить»/трейлер/закладка проверены
   live на touch; TV/API28 — только отдельные инструментальные/JVM-тесты, не
   полный live-прогон.
2. **Живые сценарии T70/T74/T78/T82** выполнены только на touch API 30. На TV
   API 31 и API 28 полные живые сценарии не выполнялись; там пройдены только
   отдельные инструментальные тесты и JVM/анализ кода (§2.1) — это не считается
   прохождением полного сценария на этих профилях. Ранее в этапе 3 на TV отдельно
   проверялись плотность, диагностика зеркал (T72/T73) и экран пустого каталога.
3. **T53/T55/T58/T61/T62 этапа 2** не объявляются пройденными: реальное
   воспроизведение/возврат позиции (MediaCodec), реальный fullscreen/поворот,
   реальные 403/5xx сайта остаются частичными/открытыми, как в `STAGE-2-REPORT.md`.
4. **T74:** на touch подтверждены отсутствие смены/предупреждения от «Проверить»,
   предупреждение при тестовой сессии и перенос допустимых path/query в URL WebView
   при ручном выборе; выбранное зеркало hdrezka.fi ответило HTTP 404 на поиск, а
   снимок карточки не подтверждает загрузку содержимого — это внешняя недоступность
   страницы на зеркале, не дефект переноса адреса. На TV/API28 полный live-сценарий
   не выполнялся. Значение `lastMirror` в prefs в этом прогоне отдельно не
   выгружалось (в автотестах `MirrorManager`/`MirrorProbe` проверяется неизменность
   состояния и правила автосмены).
5. **API 24** отсутствует в SDK; использован API 28 с WebView 66. Реальные
   устройства/приставки и аккаунт не использовались; проверки на реальном Android TV
   остаются на приёмку владельца.
6. Коммит, push, тег, релиз и этап 4 не выполнялись; самостоятельная проверка отчёта
   не запускалась.

## 6. Итог окончательного закрытия

- **Исправленные формулировки:**
  - В `STAGE-3-REPORT.md` (§6/§6.1) и `STAGE-3-CLOSURE-REPORT.md` (§2/§2.1) для
    T70/T74/T78/T82 раздельно указано по профилям: полный live-сценарий выполнен
    только на touch API 30; на TV API 31 и API 28 полные сценарии не выполнялись,
    а пройденные там проверки — отдельные инструментальные тесты, JVM-тесты и
    анализ кода. Убраны формулировки, по которым TV/API28 могли выглядеть как
    прохождение полного сценария.
  - В строке T74 обоих отчётов и в `closure-t74.txt` разделены факты: приложение
    сохранило допустимые path/query в URL WebView при ручном выборе зеркала и
    показало предупреждение при тестовой сессии; выбранное зеркало hdrezka.fi
    ответило HTTP 404 на поиск (снимок показывает экран ошибки, не результаты), а
    снимок карточки показывает пустую страницу без содержимого — успешная загрузка
    содержимого не подтверждена; внешняя недоступность страницы не представлена как
    дефект переноса адреса.
  - Добавлен сохранённый исходный снимок
    [closure-t74-card-dialog.png](STAGE-3-EVIDENCE/screenshots/closure/closure-t74-card-dialog.png)
    (проверено: только диалог зеркал и подписи переводов, личных данных/cookie нет);
    ссылка в `closure-t74.txt` теперь существует. Формулировки про TV/API28 в
    протоколах `closure-t70.txt`, `closure-t74.txt`, `closure-t78.txt`,
    `closure-t82.txt` и `closure-build-and-tests.txt` уточнены.
  - В `README.md` уточнено ограничение Premium/недоступного перевода (показ
    сообщения сайта и безопасный Back подтверждены стендовой симуляцией, живой
    ответ сайта не получен) и что перенос пути/query при выборе зеркала не
    гарантирует успешную загрузку страницы на этом зеркале. В `SPEC.md` §10.3
    добавлена сводка фактических границ проверки; требования FR-16/FR-17 по
    существу не менялись (кроме ранее внесённых T78/INCOMPLETE_LOAD).
- **Точные статусы:**
  - **T70:** полный live — только touch API 30 (протокол `closure-t70.txt`);
    TV API 31 и API 28 — не полный live, только отдельные инстр. тесты + JVM +
    анализ кода.
  - **T74:** touch API 30 — live в части переноса адреса/предупреждения/отсутствия
    смены от «Проверить», с ограничением: hdrezka.fi вернул HTTP 404 на поиск,
    содержимое карточки не подтверждено (пустой снимок); TV API 31 и API 28 —
    полный live не выполнялся, только отдельные инстр. + JVM + анализ кода.
  - **T78:** полный live — только touch API 30 (протокол `closure-t78.txt`);
    TV API 31 — ранее только отдельный live-экран пустого каталога, полный T78 не
    выполнялся; API 28 — полный live не выполнялся; на TV/API28 — отдельные инстр.
    + JVM + анализ кода.
  - **T80:** **частично** — Play/«Продолжить»/трейлер/закладка live на touch;
    сообщение о недоступном переводе и безопасный Back проверены только
    симуляцией штатного обработчика сайта, живой ответ сайта не получен; путь
    «Продолжить» через историю не замерялся; TV/API28 — полный live не выполнялся.
  - **T82:** полный live — только touch API 30 (протокол `closure-t82.txt`);
    TV API 31 и API 28 — не полный live, только отдельные инстр. + JVM + анализ
    кода.
  - **T53/T55/T58/T61/T62** этапа 2 не менялись и остаются частичными/открытыми
    (без нового фактического прогона); формулировки в отчётах это сохраняют.
- **Проверки файлов:** изменена только документация/evidence (код не менялся);
  повторная сборка APK и запуск эмуляторов не выполнялись. Ранее проверенная
  сборка имеет SHA-256 APK
  `73875894237c79e1b62151170c2396220f0b6a7d12709ba418170bdca214fd16`
  (test APK `d577185060022ef53227724244883821d7672f08220822bdf9350227d57df6c7`).
  Выполнены `git diff --check` и проверка существования всех Markdown-ссылок и
  упоминаний файлов в обновлённых отчётах, протоколах и `STAGE-3-EVIDENCE/README.md`;
  статусы T70/T74/T78/T80/T82 и T53/T55/T58/T61/T62 сверены между `SPEC.md`,
  `README.md`, `STAGE-3-REPORT.md`, `STAGE-3-CLOSURE-REPORT.md` и
  `STAGE-3-EVIDENCE/README.md`.
- **Оставшиеся ограничения:** T80 (недоступный перевод — только стендовая
  симуляция; путь «Продолжить» через историю не замерялся), отсутствие полных
  live-прогонов T70/T74/T78/T82 на TV API 31 и API 28, открытые T53/T55/T58/T61/
  T62 этапа 2, внешняя HTTP 404/пустая страница hdrezka.fi в T74, отсутствие
  образа API 24 и проверки на реальном устройстве/аккаунте. Коммит, push, тег,
  релиз и этап 4 не выполнялись; самостоятельная проверка отчёта не запускалась.
