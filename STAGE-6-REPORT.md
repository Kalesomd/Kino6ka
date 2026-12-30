# STAGE-6-REPORT — устойчивость правил сайта и предрелизная проверка

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
`targetSdk 36`, без новых зависимостей; версия, подпись и релизные настройки не
менялись. Коммиты, push, тег, релиз, публикация правил и переход к этапу 7 не
выполнялись. Пользовательские данные, `keys/` и отчёты этапов 1–5 не
изменялись. Отчёт не означает приёмку владельцем.

**Финальный APK (чистая temp-сборка закрытия этапа 6):**
- SHA-256 `c02a11d493eaf5bf85a7efaaee2550f1be711f687de46511e296a64af804e009`
  (7 589 587 Б);
- androidTest APK SHA-256
  `b097a8772b8b1e2ea337a9ea8f13eaaaacff489d1de62360aa5eba25fc9c63a8`
  (758 364 Б);
- V2 Signer `CN=Android Debug`, сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.

Предыдущая сборка этапа 6 до закрытия (`f7aa3931...`, 7 586 067 Б) заменена
финальной сборкой закрытия. Исправление T122 (подтверждение удаления
неподтверждённого файла без резервной копии) дало сборку
`78879e867fb8238b93b07880fd080825cce7b4afa1ef2cf93c891ec989f66131`
(7 590 023 Б, 116/116×3); подробности —
[STAGE-6-T122-FIX-REPORT.md](STAGE-6-T122-FIX-REPORT.md). Ориентир этапа 5
(принятая точка): `35eb3dee...` (7 570 239 Б). Доказательства — в
[STAGE-6-EVIDENCE/README.md](STAGE-6-EVIDENCE/README.md), закрытие —
в [STAGE-6-CLOSURE-REPORT.md](STAGE-6-CLOSURE-REPORT.md).

## 1. Исходное состояние и найденные риски

- HEAD `028411883fab8aa7c16ee73fa84914317d55e2ba`, незакоммиченное дерево
  этапов 2–5 и закрытия; базовые тесты до изменений: **JVM 77/77**,
  инструментальные **92/92 × 3** (touch API 30, TV API 31, API 28).
- Прежний пин правил:
  `remoteRules.sha256 = 2c3047057d87bdf47e2bc29cd3877b9b53fcd1aec95b729af33c7a577e48a63c`;
  `remoteRules.url` указывал на обычный `rules.json`.
- **Ключевой риск:** `RemoteRules` принимал только canonical SHA-256, равный
  пину встроенной копии. Изменённые правила доставить без нового APK было
  нельзя; называть это полноценным обновлением было бы неверно.
- Дополнительные риски baseline: автоматические редиректы без ограничения
  хоста; неатомарная запись (`file.delete()` + `renameTo`); отсутствие версии
  и защиты от отката; терпимый разбор некорректных regex; отсутствие политики
  критических полей; UI показывал только дату файла.
- Реальные ТВ-приставка и сенсорное устройство на момент проверки отсутствуют
  (`adb devices` пуст); использованы одноразовые AVD `Stage6_*` (пользовательские
  AVD не тронуты). Базовый протокол — [STAGE-6-EVIDENCE/protocols/baseline.txt](STAGE-6-EVIDENCE/protocols/baseline.txt).

## 2. Механизм обновления правил и ограничения

Реализован **подписанный пакет правил** (полная схема доверия —
[STAGE-6-EVIDENCE/protocols/remote-rules-trust.txt](STAGE-6-EVIDENCE/protocols/remote-rules-trust.txt)):

- **Формат:** JSON `{format:"hdrezka-rules-package", formatVersion:1,
  packageVersion, rulesSha256, rulesHex, signature}`. `rulesHex` — точные байты
  `rules.json`; `rulesSha256` — их SHA-256; подпись `SHA256withRSA` (RSA
  PKCS#1 v1.5) охватывает строку `HDREZKA-RULES-PACKAGE-V1\n<version>\n` +
  точные байты правил.
- **Ключи:** публичный RSA-2048 ключ зашит в приложение (`RulesTrust`,
  SHA-256 DER `8a5c6aad90a6246266e6632da3fee23e655ae18fe4ae37d9c550975e78c28545`);
  закрытый ключ создан и хранится **вне репозитория/APK/evidence**; его
  содержимое и путь в материалы не включены. На финальном APK рабочий ключ
  проверен локальными подписанными пакетами через штатные
  `RulesPackageVerifier()`/`RemoteRules` (без подмены ключа): mutable-пакет v2
  принят и применён после перезапуска, critical-пакет отклонён, подмена
  байта/версии отклонена (см. `protocols/closure-working-key.txt`).
- **Проверка до сохранения:** HTTPS-источник из встроенных правил; только
  HTTPS/порт 443; ручные редиректы только на тот же хост (максимум 3);
  таймауты 10/15 с; лимит 256 КБ; строгий JSON/hex/UTF-8; SHA-256; подпись;
  строгий разбор `schemaVersion=1` (типы/поля/regex/селекторы); политика
  критических полей; самосогласованный canonical pin `remoteRules.sha256`.
- **Что можно менять удалённо:** `pages`, `keepAlways`, `css`, `adBlock`,
  `resume`. **Нельзя:** `schemaVersion` (только 1), `startUrl`, `mirrors`,
  `allowedHosts`, `remoteRules.url`; эти поля должны точно совпадать со
  встроенными. `remoteRules.sha256` обязан быть canonical-хешем самих
  удалённых правил.
- **Откат/версия (единое правило закрытия):** `floorBundled =
  max(bundledRulesVersion, RulesTrust.BUNDLED_RULES_VERSION, 1)`. Пакет (кэш
  или новый) применяется только при `packageVersion > floorBundled`; версия
  ниже/равная встроенной встроенные правила не перекрывает
  (`rollback_bundled`/`not_newer_bundled`). Более старая, чем
  `installed_version`, версия отклоняется (`rollback`). При целом кэше та же
  версия — `not_newer` (проверяется по диску, в том числе при прямом fetch).
  При отсутствующем/повреждённом кэше повтор той же версии допустим только
  при совпадении сохранённых `installed_package_sha256` и
  `installed_rules_sha256` (иначе `same_version_mismatch` /
  `same_version_unverified`); другое содержимое под той же версией не
  принимается. `installed_version`, хеши принятого пакета/правил и `last_fetch`
  — в `remote_rules` prefs.
- **Хранение:** `filesDir/rules_remote.json` пишется двухфазно: temp+`flush/
  fd.sync` → резервная копия прежнего файла `.bak` → commit pending-меток →
  атомарный `renameTo` → commit `installed_version`/хешей/`last_fetch` с
  удалением pending. При сбое commit после rename файл восстанавливается из
  `.bak` (или удаляется, если прежнего кэша не было), pending очищается,
  операция возвращает `meta_failed` и следующее чтение видит прежнюю версию.
  При аварийном завершении в окне pending следующий старт откатывает
  неподтверждённую замену; если откат невозможен, правила не применяются
  (`null`/`recovery_failed`). Ошибка записи/rename/backup не удаляет прежнюю
  проверенную копию; неполный `.tmp` очищается/игнорируется; исправный кэш не
  удаляется до подтверждения нового пакета. При любой ошибке загрузки/проверки
  приложение работает на последней проверенной копии или встроенных правилах.
- **Лимит:** успешная загрузка обновляет `last_fetch` и блокирует повтор на 12
  часов; ошибки не сдвигают `last_fetch`.
- **Момент применения:** `MainActivity.onCreate` один раз выбирает `rules` до
  создания WebView/UiFilter/AdBlocker/навигации; новый пакет вступает в силу
  при следующем запуске, открытая страница не меняет конфигурацию частично.
  «О приложении» показывает версию и дату проверенной удалённой копии.
- **Ограничение:** реальный подписанный пакет в удалённый URL **не
  публиковался**; URL в assets — зарезервированный путь
  `.../assets/rules-package.json`. Загрузка по сети проверена воспроизводимым
  локальным стендом (`ServerSocket` + тестовый транспорт + временные RSA-ключи)
  и ручным инструментом `STAGE-6-EVIDENCE/tools/rules_package_tool.py`.
- **Совместимость minSdk 24:** используются только JCA API 1+
  (`KeyFactory RSA`, `X509EncodedKeySpec`, `SHA256withRSA`, SHA-256) и
  собственный hex-кодек (без `java.util.Base64` API 26+); подтверждено JVM,
  lint NewApi 0 errors и прогоном на API 28 (ближайший доступный образ; AVD
  API 24 отсутствует).

## 3. Изменения правил сайта и рекламных запросов

Подробное live-исследование и доказательства — [STAGE-6-EVIDENCE/protocols/site-rules-research.txt](STAGE-6-EVIDENCE/protocols/site-rules-research.txt).
Проверены live (touch API 30, гостевой сайт): главная `/`, поиск
`/search/?...q=Матрица` (9 результатов), каталог `/films/` (36 карточек),
карточка «Матрица» (duration 8201.652 c, PlayerJS/поток
`stream.voidboost.one` и постеры загружаются), `/login/` (отдельный экран с
формой входа), скрытые попапы `#login-popup/#register-popup/#ps-overlay-wrap`.
Снимки — `STAGE-6-EVIDENCE/screenshots/touch-live-*.png`.

Изменения `assets/rules.json` и их live-доказательства:

1. **`hideSelectors += "#b-post__prem_holder"`.** Live DOM карточки содержит
   `<div id="b-post__prem_holder" ...>` внутри сохраняемого
   `.b-content__main`; старый селектор `.b-post__prem_holder` (класс) даёт 0
   совпадений. При принудительном показе uifilter добавляет `tv-hidden`
   (computed display none). Причина — скрыть Premium-промо-оверлей, не
   затрагивая плеер/описание.
2. **`/j/andt\.js` → `/j/andt\.js(?:[?#]|$)`.** Live URL
   `https://hdrezka-home.tv/j/andt.js`; уточнение не блокирует похожие имена
   (`andt.js.map` проходит тестом), сохраняя блокировку подтверждённого
   same-site ad-скрипта. `ads.js` и `playerjs63.js` не блокируются.
3. **Новый узкий шаблон**
   `^https?://(?:[a-z0-9-]+\.)?get2\.fun/point/\?method=video_link2(?:&|$)`.
   Live HTML карточки содержит base64-URL `get2.fun/point/?method=video_link2&xl=`
   в функции `mbn2r056csd3`, используемой как `abfn` в VAST-конфиге
   `franecki.net`. Прямой сетевой запрос к get2.fun не перехвачен (upstream
   VAST уже заблокирован), поэтому правило честно помечено как защитное/
   неподтверждённое сетевым запросом; широкий `blockHosts` не добавлялся.
4. **`remoteRules.url`** переведён на зарезервированный путь подписанного
   пакета; canonical-пин встроенных правил пересчитан:
   `0882eb013bffc3c320f02e02b6962eb8eb18bdb030ee30e7dc0bc907fe84f420`.
   Проверка целостности `RulesIntegrity` сохранена.

Подтверждённая live реклама/ротация: `franecki.net` (script `/js/lib.js?gfp=`
и VAST `/assets/vendor/*.xml?v=3.0...`), fallback `franeski.net/js/lib.js?gfp=`,
`getter.fun` (отдельный исследовательский GET вернул ротационный домен
`ad2the.net`), `an.dittolytics.com/api`, `/j/andt.js`. Широкие host-правила
для `ad2the.net`/`franeski.net` не добавлялись: ротация уже покрывается
существующим `/js/lib\.js\?gfp=`. Положительные/отрицательные тесты:
`AdBlockerPatternsTest` (JVM), `Stage6RulesPackageInstrumentedTest`
(asset-матрица и WebViewConfigurator: ad-субресурс блокируется, main-frame/
постер/HLS/вход проходят). Тестовое/неподтверждённое правило — только
`get2.fun/point` (оговорено выше).

## 4. Матрица T111–T126

| # | Проверка / метод | Ожидание | Фактический результат |
|---|---|---|---|
| T111 | JVM baseline + git/подпись/устройства; протокол `baseline.txt` | Зафиксированы HEAD, версия, подпись, пин, базовые тесты, доступность устройств; риски и схема доверия | **Пройдено.** HEAD `02841188...`, 1.0.33/10033, сертификат `78b334dc...`, пин `2c304705...`, JVM 77, 92×3; реальных устройств нет (`adb devices` пуст); риски зафиксированы. |
| T112 | JVM `RulesIntegrityTest`; инструментальные `Stage6RulesPackageInstrumentedTest`; чистая установка финального APK | Встроенные правила проходят strict schema 1, canonical pin совпадает, без кэша используются встроенные правила | **Пройдено.** Asset strict parse/pin/матрица рекламы — OK; чистые данные на всех 3 профилях — 111/111; pin `0882eb01...`. |
| T113 | Live touch API 30 (гость): home/search/catalog/title/player/login/popups + финальный smoke; синтетический DOM-тест | Страницы/плеер/вход работают; новые/спорные селекторы подтверждены DOM; необходимые элементы не скрыты | **Пройдено частично live.** Главная (снимок), поиск (9), каталог (36), «Матрица» (поток/плеер/постеры), `/login/` (форма), попапы в DOM; `#b-post__prem_holder` скрыт. TV live не проверялся; реальные устройства — нет. |
| T114 | Live-наблюдение + `AdBlockerPatternsTest`/`Stage6RulesPackageInstrumentedTest`/WebViewConfigurator-тест | Подтверждённые рекламные запросы/хосты блокируются; ротация через узкий URL-шаблон, необходимые ресурсы проходят | **Пройдено live+тестами.** franecki script/VAST, franeski fallback, ad2the rotation (pattern), getter.fun, dittolytics, andt.js; постеры/поток/playerjs/ads.js/login проходят. `get2.fun/point` — защитное неподтверждённое сетевым запросом. |
| T115 | JVM `AdBlockerPatternsTest` + asset-матрица `Stage6RulesPackageInstrumentedTest` | `auid/adwuid/dmpguid//assets/pack//gfp/andt` блокируют подтверждённые/сохранённые ad-URL и не блокируют похожие необходимые | **Пройдено тестами.** Положительные и отрицательные пары для всех шаблонов; `assets/packages`, `lib.js?v=2`, `lib.js?gfp_extra=1`, `andt.js.map`, `get2.fun/other`, `method=video_link` проходят. Live подтверждены `/js/lib.js?gfp=`, `/j/andt.js`, VAST `/assets/vendor/`. |
| T116 | JVM `RulesPackageCryptoTest`; `Stage6RulesPackageInstrumentedTest`; `Stage6RemoteRulesInstrumentedTest`; `Stage6WorkingKeyInstrumentedTest`; API 28; lint | Формат пакета, подпись точных байт+версии, SHA-256, публичный ключ в APK, закрытый вне репо; рабочий ключ проверен штатным verifier/RemoteRules; minSdk 24 | **Пройдено** (с оговоркой: отдельного AVD API 24 нет). JVM 3 теста, Android API 28/30/31; публичный ключ RSA-2048 валиден (`8a5c6aad...`), соответствие рабочему закрытому ключу подтверждено; подписанный рабочим ключом mutable-пакет v2 принят и применён после перезапуска, critical-пакет и подмена байта/версии отклонены; закрытый ключ в APK/Git/evidence отсутствует; lint NewApi 0 errors. |
| T117 | `Stage6RulesPackageInstrumentedTest` (verifier tamper) + `Stage6RemoteRulesInstrumentedTest` + `Stage6WorkingKeyInstrumentedTest` | Неверная подпись/хеш/schema/format/version/JSON/UTF-8/структура отклоняются до сохранения/применения | **Пройдено.** bad_signature_or_hash, bad_hash, bad_version, bad_format, bad_format_version, bad_rules_hex, bad_package_json, unknown_field, unsupported_schema, bad_rules_json, bad_page_regex, bad_adblock_regex — все отклонены; подмена байта/версии рабочего пакета → bad_signature_or_hash; файл/prefs не созданы. |
| T118 | JVM `RulesRemotePolicyTest`; verifier/fetch critical tests; `Stage6WorkingKeyInstrumentedTest` | Разрешены только mutable-секции; изменение startUrl/mirrors/allowedHosts/remoteRules.url или отсутствие self-pin отклоняется | **Пройдено.** Подписанные critical-изменения → `critical_field:*`; отсутствие pin update → `pin_mismatch`; mutable marker `#stage6-test-marker` принят и применён в `loadCached`; подписанный рабочим ключом v2 с `#working-key-marker` принят и применён после перезапуска, v3 с `allowedHosts += evil.example` отклонён с сохранением кэша v2. |
| T119 | `Stage6RemoteRulesInstrumentedTest` (local server), `RulesTransportTest`, `UrlConnectionRulesTransport` | HTTPS-only, явный источник; same-host redirect допустим, cross-host блокируется до запроса; таймаут/сеть/HTTP 500/размер/HTTP-source — безопасный отказ | **Пройдено на локальном стенде.** same-host redirect → Updated; cross-host → redirect_blocked без запроса evil; timeout/IOException → network; HTTP 500/too_large/too_many_redirects; http source → invalid_source без сети. Реальный HTTPS-источник не публиковался. |
| T120 | `Stage6RemoteRulesInstrumentedTest.bundledVersionFloor...`, `corruptCacheSameVersion...`, `rollback...` | Единое правило версий: учёт `RulesTrust.BUNDLED_RULES_VERSION`, отказ старого кэша/сервера, повтор той же версии только с совпавшими хешами при повреждённом/отсутствующем кэше; фактические правила | **Пройдено.** APK A (bundled 1) принимает remote v2; APK B (bundled 3) с кэшем v2 применяет встроенные v3; сервер v2 → rollback_bundled без изменения файла/prefs; v3 равен встроенной → not_newer_bundled; signed v4 → Updated(4) и применён при следующем запуске; отсутствующий/повреждённый кэш + повтор v2 теми же байтами → Updated(2) и восстановление; другим содержимым → same_version_mismatch; без хешей → same_version_unverified; целый кэш + повтор → not_newer даже без loadCached; проверяются фактические селекторы-маркеры выбранных правил. |
| T121 | `Stage6RemoteRulesInstrumentedTest.successful...`/ошибки | Успех обновляет last_fetch; повтор <12ч без сети; после 12ч разрешён; ошибки не сдвигают last_fetch | **Пройдено.** immediate v3 → Skipped throttled (запросов к серверу 0); +12ч → Updated(3); HTTP500/timeout метку времени не меняют, последующий успех на том же времени проходит. |
| T122 | `Stage6RemoteRulesInstrumentedTest.writeFailure...`, `firstUpdateActivationCommitFailure...`, `pendingDeleteFailure...`, `pendingCrashWithoutBackup...`, `metadataCommitFailure...`, `pendingMarkerAfterCrash...` | Сбой записи/занятый temp не уничтожает старую копию; .tmp игнорируется; сбой prefs после rename согласован; при отсутствии `.bak` удаление неподтверждённого файла подтверждается фактически (false/исключение/файл остался → pending сохраняется, файл не применяется, новая загрузка не обходит восстановление); повреждённый кэш → встроенные и восстановление | **Пройдено** (исправление T122). temp-каталог → write_failed, v2 цела; partial `.tmp` удалён; corrupted main → fallback/восстановление; прежний кэш при сбое активации → meta_failed, откат к точным байтам v2, prefs/pending согласованы, следующий запуск применяет v2; первый update без кэша + сбой активации: удаление успешно → файла/pending нет, встроенные правила; удаление не удалось (`false`/исключение/файл остался) → meta_failed, pending и файл сохранены, `loadCached` null/встроенные правила, `fetch` → recovery_failed без сети; позднее удаление → очистка pending и следующее v3 устанавливается; аварийное завершение без backup (успех/отказ удаления) проверено; полный прогон 116/116×3. |

| T123 | `Stage6RemoteRulesInstrumentedTest` (новый экземпляр = перезапуск), кодовый контроль порядка `MainActivity.onCreate` | Пакет сохраняется, открытая страница не меняется; при следующем запуске правила выбираются один раз до WebView/UiFilter/AdBlocker; About показывает версию/дату | **Пройдено частично.** `loadCached` нового экземпляра применяет marker v2/v3; `MainActivity` выбирает `rules` до `setContentView`/WebView; About-строка обновлена (`удалённые vN (дата)`), но отдельным UI/live-ассертом не проверялась; смена на лету не заявляется. |
| T124 | `STAGE-6-EVIDENCE/protocols/upgrade.txt`, `closure-bundled-version-upgrade.txt` (API 28) | Установка финального APK поверх этапа 5 сохраняет библиотеку/историю/настройки/material_preferences | **Пройдено.** Установка `c02a11d4...` поверх `35eb3dee...`: version 3, favorites=1, history card:films:id:981 сохранена (translator=56/Дубляж, time_sec=297), material_preferences (238/Оригинал (+субтитры), pjs:english/English/en, explicit_off=0), настройки 125/dark/720/last_mirror сохранены. |
| T125 | Финальная чистая сборка закрытия; JVM 87; инструментальные 111×3; lint; `node --check`; `git diff --check`; live smoke правил этапа 6 | Регрессия всех функций, сборка и живой сайт работают; исходники чистой сборки совпадают с деревом | **Пройдено (автоматические проверки).** JVM 87/87; 111/111 touch API30 (148.242 с), TV API31 (170.606 с), API28 (132.491 с); lint 0 errors/139 warnings; node/diff OK; 141 исходный файл temp/дерево — 0 различий. Live touch smoke (главная/карточка «Матрица»: фильтр/hidePrem, duration/stream/qualities) и DOM/рекламные проверки выполнены на той же `rules.json` в этапе 6; код закрытия изменяет только `RemoteRules` (загрузка/версии/кэш) и повторного live-прогона в закрытии не было. TV live и реальные устройства не проверялись. |
| T126 | Ручные проверки на реальных целевых устройствах | Проверено на реальной ТВ-приставке и сенсорном устройстве без вмешательства в данные; иначе явно «не проверено» | **Не проверено на реальных устройствах** (`adb devices` пуст). Только одноразовые эмуляторы; живой TV-сценарий и реальные устройства остаются непроверенными. **T126 не пройден** (в том числе после исправления T122; реальные устройства не тестировались); итоговый вердикт — ниже. |

## 5. Чистая сборка, тесты и хеши (закрытие)

- Temp-сборка `/private/tmp/stage6c2-final.09iX85/android` (без `.git/build/
  .gradle/.kotlin/.idea/keystore.properties/local.properties/*.iml`):
  `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest`,
  `lintDebug` — BUILD SUCCESSFUL (36 с, 82 задачи, все выполнены).
- **APK** `c02a11d493eaf5bf85a7efaaee2550f1be711f687de46511e296a64af804e009`
  (7 589 587 Б); **androidTest APK**
  `b097a8772b8b1e2ea337a9ea8f13eaaaacff489d1de62360aa5eba25fc9c63a8`
  (758 364 Б); версия 1.0.33/10033, debug-сертификат `78b334dc...`.
- **JVM:** 87/87 (`RulesPackageCryptoTest`, `RulesRemotePolicyTest`,
  `AdBlockerPatternsTest`, `RulesTransportTest` + прежние 77).
- **Инструментальные:** 111/111 на `Stage6C_Touch_API30` (148.242 с),
  `Stage6C_TV_API31` (170.606 с), `Stage6C_API28` (132.491 с), включая все
  105 тестов до закрытия и 6 новых: 4 сценария в
  `Stage6RemoteRulesInstrumentedTest` (всего 12) и 2 в
  `Stage6WorkingKeyInstrumentedTest` (рабочий ключ через штатный
  `RulesPackageVerifier()`/`RemoteRules`).
- **Lint:** 0 errors / 139 warnings; `node --check` tvkeys.js/uifilter.js и
  `git diff --check` — OK. Исходники temp-сборки и дерева: 141 файл, 0
  различий (android без build/.gradle/.kotlin/.idea/keystore/local/*.iml).
- Подробно — [STAGE-6-EVIDENCE/protocols/closure-build-and-tests.txt](STAGE-6-EVIDENCE/protocols/closure-build-and-tests.txt);
  первичная сборка до закрытия сохранена в
  [STAGE-6-EVIDENCE/protocols/build-and-tests.txt](STAGE-6-EVIDENCE/protocols/build-and-tests.txt).
- После исправления T122 — сборка `78879e86...` (7 590 023 Б): JVM 87/87,
  инструментальные 116/116 на touch API30 (202.113 с), TV API31 (166.619 с),
  API28 (135.938 с), lint 0 errors/139 warnings, 141 файл совпадает;
  обновление поверх этапа 5 на API28 сохранило данные; подробности —
  [STAGE-6-EVIDENCE/protocols/t122-rollback.txt](STAGE-6-EVIDENCE/protocols/t122-rollback.txt)
  и [STAGE-6-T122-FIX-REPORT.md](STAGE-6-T122-FIX-REPORT.md).

## 6. Обновление поверх этапа 5

На API 28 установлен финальный APK `c02a11d4...` поверх принятой сборки этапа
5 `35eb3dee...` без очистки данных. Сохранены: SQLite v3, favorites=1,
history (card:films:id:981, translator=56/Дубляж, time_sec=297),
material_preferences (`238/Оригинал (+субтитры)`,
`pjs:english/English/en`, explicit_off=0), настройки `subtitle_scale=125`,
`subtitle_background=dark`, `quality_preference=720`, `last_mirror`. Старый
неподписанный кэш правил не мешает запуску (тесты повреждённого кэша).
Детали — [STAGE-6-EVIDENCE/protocols/upgrade.txt](STAGE-6-EVIDENCE/protocols/upgrade.txt)
и [STAGE-6-EVIDENCE/protocols/closure-bundled-version-upgrade.txt](STAGE-6-EVIDENCE/protocols/closure-bundled-version-upgrade.txt).

## 7. Непроверенные сценарии и вердикт

**Непроверено / ограничения:**
- Реальные ТВ-приставка и сенсорное устройство (ручные сценарии, реальный
  пульт/касание, фактическое время старта видео на целевом железе) — не
  проверялись; `adb devices` пуст. TV live на эмуляторе также не проводился
  (TV API 31 проверен инструментальными тестами).
- Публикация реального подписанного пакета в удалённый URL не выполнялась;
  сетевая загрузка и все отрицательные случаи проверены локальным стендом, а
  не реальным GitHub URL. Рабочий ключ подписи проверен локальными
  подписанными пакетами через штатный verifier/RemoteRules; закрытый ключ
  хранится вне репозитория, его путь/содержимое в материалы не включены;
  процесс его хранения/ротации и публикации в этап 6 не входил.
- Отдельного AVD API 24 нет; minSdk 24 подтверждён только используемыми JCA
  API 1+, lint NewApi и прогоном на API 28.
- `get2.fun/point` — защитное правило по live HTML/VAST-признаку, сетевой
  запрос не перехвачен; `ad2the.net`/`franeski.net` как отдельные хосты не
  блокируются (ротация покрыта URL-шаблоном).
- Отображение версии/даты удалённых правил в «О приложении» не проверялось
  отдельным UI/live-ассертом.
- T40/T53 и прочие live-границы этапов 4–5 сохраняются (нативные `<track>`
  проверены стендом; T53 подтверждён live частично).

**Вердикт: НЕ ГОТОВО к предрелизной приёмке.** T126 не пройден. T122
исправлен и покрыт инструментальными сценариями (116/116×3). Причины
неготовности: обязательные ручные проверки на реальной ТВ-приставке и
сенсорном устройстве не выполнены (устройства недоступны), реальный
подписанный пакет правил не опубликован и не проверен по реальному
HTTPS-источнику, отдельного AVD API 24 для minSdk-проверки нет (minSdk 24 не
проверен запуском), а для деплоя требуется повышение версии и сверка подписи
с установленным приложением (текущий выпуск для деплоя **BLOCKED**; подробности
— [STAGE-6-T122-FIX-REPORT.md](STAGE-6-T122-FIX-REPORT.md)).
