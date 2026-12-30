# STAGE-6-CLOSURE-REPORT — закрытие этапа 6

**Сборка:** `io.github.kalesomd.hdrezka` 1.0.33 (versionCode 10033), `minSdk 24`,
`targetSdk 36`; версия, подпись и релизные настройки не менялись. Коммиты,
push, тег, релиз, публикация правил и переход к этапу 7 не выполнялись;
пользовательские данные, `keys/` и отчёты этапов 1–5 не изменялись.

**Финальный APK (чистая temp-сборка закрытия):**
- каталог `/private/tmp/stage6c2-final.09iX85/android` (без `.git/build/.gradle/
  .kotlin/.idea/keystore.properties/local.properties/*.iml`);
- **APK:** SHA-256
  `c02a11d493eaf5bf85a7efaaee2550f1be711f687de46511e296a64af804e009`,
  7 589 587 Б;
- **androidTest APK:** SHA-256
  `b097a8772b8b1e2ea337a9ea8f13eaaaacff489d1de62360aa5eba25fc9c63a8`,
  758 364 Б;
- V2 Signer `CN=Android Debug`, сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.

Предыдущая сборка этапа 6 до закрытия (`f7aa3931...`, 7 586 067 Б) заменена
этой финальной сборкой. Принятая точка этапа 5: `35eb3dee...`.
Доказательства — [STAGE-6-EVIDENCE/README.md](STAGE-6-EVIDENCE/README.md) и
протоколы `STAGE-6-EVIDENCE/protocols/closure-*.txt`.

## 1. Причина дефекта

1. **Старый кэш перекрывал более новые встроенные правила.**
   `RemoteRules.loadCached()` сравнивал версию кэша только с
   `installed_version` из prefs и не учитывал
   `RulesTrust.BUNDLED_RULES_VERSION`. После установки APK с более новыми
   встроенными правилами оставшийся подписанный кэш старой версии мог
   продолжать применяться.
2. **Повтор той же версии не проверял содержимое.**
   При повреждённом/отсутствующем кэше разрешалась перезагрузка той же
   версии без сверки с принятым содержимым: подписанный пакет с другим
   содержимым под тем же номером версии мог заменить правила.
3. **Несогласованность при сбое prefs после замены файла.**
   Файл кэша заменялся до сохранения `installed_version`/`last_fetch`; при
   сбое `prefs.commit()` операция возвращала ошибку, но новый файл уже лежал
   на диске и мог примениться на следующем запуске без согласованной версии.

## 2. Единое правило версий и запись

Реализовано в `android/app/src/main/java/io/github/kalesomd/hdrezka/RemoteRules.kt`.

**Единое правило версий:**
- `floorBundled = max(bundledRulesVersion, RulesTrust.BUNDLED_RULES_VERSION, 1)`.
  В production используется `RulesTrust.BUNDLED_RULES_VERSION` (=1); параметр
  `bundledRulesVersion` нужен для инструментальной проверки сценария APK с
  более новой встроенной версией. `installed_version` не может разрешить
  откат ниже `RulesTrust.BUNDLED_RULES_VERSION`.
- Пакет (кэш или новый) применяется только при `packageVersion > floorBundled`:
  версия ниже встроенной → `rollback_bundled` (для нового) / fallback на
  встроенные (для кэша); версия, равная встроенной, встроенные правила не
  перекрывает → `not_newer_bundled`.
- Версия ниже `installed_version` отклоняется (`rollback`); исправный файл
  кэша при этом не удаляется.
- При целом кэше та же версия → `not_newer`; проверка идёт по диску (хеш
  сохранённого пакета), а не только по памяти экземпляра, поэтому работает и
  при прямом `fetch` без предварительного `loadCached`.
- При отсутствующем/повреждённом кэше повтор ровно той же
  `installed_version` допускается только при совпадении сохранённых
  `installed_package_sha256` и `installed_rules_sha256` с проверенным
  пакетом. Другое содержимое под той же версией → `same_version_mismatch`;
  без сохранённых хешей → `same_version_unverified`. Восстановление пишется
  только если файл кэша отсутствует/повреждён.
- Исправный кэш не удаляется до подтверждения нового пакета (отказ сервера,
  ошибка сети/проверки/записи оставляют прежнюю проверенную копию).
- Успешная активация сохраняет `installed_version`,
  `installed_package_sha256`, `installed_rules_sha256`, `last_fetch`.

**Порядок замены файла и prefs:**
1. `cleanupTemp()` → запись `rules_remote.json.tmp` с `flush/fd.sync`.
2. Резервная копия прежнего `rules_remote.json` в `rules_remote.json.bak`
   (если прежнего файла не было — без копии).
3. `commit` pending-меток (`pending_version`, `pending_package_sha256`,
   `pending_rules_sha256`).
4. Атомарный `renameTo` temp → target.
5. `commit` активации: `installed_version`, оба хеша, `last_fetch`; удаление
   pending-меток.
6. При сбое commit после rename файл восстанавливается из `.bak` (или
   удаляется, если прежнего кэша не было), pending очищается, операция
   возвращает `Failed("meta_failed")`, следующее чтение видит прежнюю версию.
   При аварийном завершении в окне pending следующий старт откатывает
   неподтверждённую замену по `.bak` и очищает pending/backup; если откат
   невозможен, `loadCached` возвращает `null` (встроенные правила), а
   `fetchCore` — `Failed("recovery_failed")`, неподтверждённая копия не
   применяется.

## 3. Матрица инструментальных проверок

Все сценарии — `Stage6RemoteRulesInstrumentedTest` (12 тестов) на локальном
стенде с временными RSA-ключами; проверяются **фактические выбранные правила**
по селекторам-маркерам, а не только счётчик версии. Полный набор — 111 тестов
на каждом из трёх профилей.

| Сценарий | Ожидание | Фактический результат |
|---|---|---|
| APK A (bundled 1) → remote v2 | v2 принят, применены удалённые правила v2 | `Updated(2)`; выбранные правила содержат `#remote-v2`, не содержат `#builtin-v1` |
| APK B (bundled 3), в данных кэш v2 | старый кэш не применяется, выбраны встроенные v3 | `loadCached(v2)=null`; выбранные правила содержат `#builtin-v3`, не содержат `#remote-v2` |
| APK B, сервер снова v2 | отказ без изменения файла/prefs | `Failed("rollback_bundled")`; байты `rules_remote.json`, `installed_version`, `installed_package_sha256` не изменились; следующее чтение снова выбирает встроенные v3 |
| APK B, сервер v3 (=встроенной) | встроенные правила не перекрываются | `Failed("not_newer_bundled")`; выбраны встроенные v3 |
| APK B, сервер signed v4 | v4 принят и применён при следующем запуске | `Updated(4)`; новый экземпляр `loadCached` выбирает `#remote-v4`, `#builtin-v3` отсутствует; `installed_version=4`, `cachedVersion=4` |
| Отсутствующий кэш, повтор v2 теми же байтами | восстановление только подтверждённого содержимого | `loadCached=null`; `Updated(2)`; файл побайтно равен принятому v2; выбраны `#remote-v2` |
| Повреждённый кэш, повтор v2 теми же байтами | восстановление | `Updated(2)`; файл восстановлен; выбраны `#remote-v2` |
| Повреждённый кэш, подписанный v2 с другим содержимым | отказ, данные не подменяются | `Failed("same_version_mismatch")`; prefs-хеши прежние; повреждённый файл не заменён `#remote-v2-other` |
| Повреждённый кэш, сохранённые хеши отсутствуют | отказ | `Failed("same_version_unverified")`; затем v3 принимается `Updated(3)` и применяется |
| Целый кэш, прямой `fetch` той же версии без `loadCached` | отказ | `Failed("not_newer")`; кэш и правила v3 сохранены |
| Сбой `commit` prefs после rename (активационный commit) при прежнем кэше | согласованный отказ, откат файла/меток | `Failed("meta_failed")`; файл откатан к точным байтам v2, `.bak` удалён, `installed_version=2`, хеши прежние, pending-ключей нет; новый экземпляр выбирает `#remote-v2`; следующая попытка принимает v3 и применяет после перезапуска. Случай без `.bak` (первое обновление) с подтверждением удаления и сохранением pending при отказе удаления исправлен в T122 — см. [STAGE-6-T122-FIX-REPORT.md](STAGE-6-T122-FIX-REPORT.md) |
| Аварийное завершение в окне pending (target v3, backup v2) | старт откатывает неподтверждённую замену | `loadCached` откатывает target к точным байтам v2, удаляет `.bak`/pending, выбирает `#remote-v2`; `installed_version=2` |
| Сбой записи/занятый `.tmp`/частичный `.tmp`/повреждённый основной кэш | прежняя проверенная копия не теряется, повреждённый кэш восстанавливается | `write_failed` при занятом temp-пути, v2 цела; после освобождения v3 записана; partial `.tmp` удалён/не помешал; corrupted main → `loadCached=null`, v3 перекачана и прочитана |

## 4. Проверка рабочего ключа

Публичный ключ проверки встроен в `RulesTrust.REMOTE_PUBLIC_KEY_HEX`
(RSA-2048, SubjectPublicKeyInfo DER); SHA-256 DER публичного ключа:
`8a5c6aad90a6246266e6632da3fee23e655ae18fe4ae37d9c550975e78c28545`.
Соответствие встроенного публичного ключа действующему закрытому ключу
подтверждено сопоставлением производного публичного ключа с константой;
закрытый ключ, его содержимое и путь в репозиторий/APK/evidence не включены.

Локальные непередаваемые пакеты (в сеть не отправлялись; проверены на
финальном APK через штатные `RulesPackageVerifier()` и `RemoteRules` без
подмены публичного ключа; тест `Stage6WorkingKeyInstrumentedTest`, 2 теста):

| Пакет | Версия | Размер | SHA-256 пакета | rulesSha256 (размер правил) | Результат |
|---|---|---|---|---|---|
| mutable v2 (`adBlock.hideSelectors += "#working-key-marker"`) | 2 | 7 949 Б | `34dafc90a29fabcb19a8f19cb2eb44b718e2c133cea80b675c2268f580c7afc1` | `97863c8e4d394c86d6874da4471891dd3404098682f1f652aca694a860f249d9` (3 628 Б) | verifier `Ok`; `RemoteRules` → `Updated(2)`; после перезапуска (`loadCached`) фактически выбраны правила с `#working-key-marker`; встроенные маркера не содержат |
| critical v3 (`allowedHosts += "evil.example"`) | 3 | 7 931 Б | `466671dc3b970363fb9be6ca8ab706b8aa3158c5fceb3c1441bcc3f8d6270ba5` | `f4256bef7745739d03d1437ac045dd9598457d13bcfe166f9a5f1f683c343cd4` (3 619 Б) | подпись валидна, но verifier → `Error("critical_field:allowedHosts")`; `RemoteRules` → `Failed("critical_field:allowedHosts")`; кэш v2 и `installed_version=2` сохранены |
| подмена байта `rulesHex` в v2 | 2 | — | — | — | verifier/RemoteRules → `bad_signature_or_hash`; кэш v2 сохранён |
| подмена `packageVersion` 2→3 без переподписи | 3 | — | — | — | verifier/RemoteRules → `bad_signature_or_hash`; кэш v2 сохранён |

В `android/app/src/androidTest/assets/` лежат только подписанные пакеты
(без закрытого ключа); локальный транспорт не использует сеть. Протокол —
[STAGE-6-EVIDENCE/protocols/closure-working-key.txt](STAGE-6-EVIDENCE/protocols/closure-working-key.txt).

## 5. Чистая сборка, тесты и хеши

- Команда: `./gradlew :app:testDebugUnitTest :app:assembleDebug
  :app:assembleDebugAndroidTest :app:lintDebug --console=plain` — BUILD
  SUCCESSFUL (36 с, 82 задачи, все выполнены).
- **JVM:** 87/87 (0 failures/errors/skipped).
- **Инструментальные:** 111/111 на одноразовых AVD:
  - `Stage6C_Touch_API30` (Android 11/WebView 91) — 148.242 с;
  - `Stage6C_TV_API31` (Android TV 12/WebView 91) — 170.606 с;
  - `Stage6C_API28` (Android 9/WebView 66) — 132.491 с.
  Все 105 прежних тестов сохранены; добавлены 4 сценария в
  `Stage6RemoteRulesInstrumentedTest` (всего 12) и 2 в
  `Stage6WorkingKeyInstrumentedTest`.
- **Lint:** 0 errors / 139 warnings (NewApi 0 errors).
- `node --check` (tvkeys.js, uifilter.js) и `git diff --check` — OK.
- Исходники чистой temp-сборки и рабочего дерева (android без
  build/.gradle/.kotlin/.idea/local.properties/keystore.properties/*.iml):
  141 файл, 0 отсутствующих, 0 лишних, 0 различающихся.
- Одноразовые AVD `Stage6C_*` удалены после проверки; пользовательские AVD
  не тронуты.

**Обновление APK поверх этапа 5 (API 28):** финальный APK `c02a11d4...`
установлен поверх принятой сборки этапа 5 `35eb3dee...` без очистки данных:
`user_version=3`, `favorites=1`, history `card:films:id:981` (translator=56
Дубляж, time_sec=297), material_preferences
(`238/Оригинал (+субтитры)`, `pjs:english/English/en`, explicit_off=0) и
настройки (`subtitle_scale=125`, `subtitle_background=dark`,
`quality_preference=720`, `last_mirror`) сохранены; версия/подпись не
менялись. Протоколы — `protocols/closure-bundled-version-upgrade.txt` и
`protocols/upgrade.txt`.

## 6. Документация и проверки

Актуализированы `SPEC.md`, `README.md`, `STAGE-6-REPORT.md`,
`STAGE-6-EVIDENCE/README.md`, `protocols/remote-rules-trust.txt`,
`protocols/upgrade.txt`; добавлены
`protocols/closure-bundled-version-upgrade.txt`,
`protocols/closure-working-key.txt`,
`protocols/closure-build-and-tests.txt`. Статусы T116, T117, T118, T120,
T122, T124, T125 обновлены по фактическим проверкам; T126 оставлен
**не пройденным**. Проверены относительные ссылки документации и отсутствие
секретов/пути рабочего закрытого ключа в evidence и отчётах.

## 6a. Статус T122 и T126 после исправления T122

- **T122 исправлен и пройден** (сборка исправления `78879e86...`, 7 590 023 Б,
  JVM 87/87, инструментальные 116/116 на touch API 30, TV API 31, API 28;
  lint 0 errors/139 warnings, 141 исходный файл совпадает, обновление поверх
  этапа 5 на API 28 сохранено). Для отката без `.bak` и pending-восстановления
  подтверждается фактическое отсутствие неподтверждённого файла; при
  `false`/исключении/оставшемся файле pending сохраняется, `loadCached`
  возвращает `null`/встроенные правила, `fetch` — `recovery_failed` без сети,
  следующее удаление очищает pending. Протоколы —
  `STAGE-6-EVIDENCE/protocols/t122-rollback.txt` и
  [STAGE-6-T122-FIX-REPORT.md](STAGE-6-T122-FIX-REPORT.md).
- **T126 остаётся не пройденным**: реальные целевые устройства не
  тестировались (на этом шаге также запрещены), настоящий HTTPS-источник не
  публиковался, AVD API 24 отсутствует. Реальные устройства станут проверяемыми
  только после разрешённого деплоя/обновления установленного приложения;
  короткий протокол владельцу — в `STAGE-6-T122-FIX-REPORT.md`. Выпуск для
  деплоя **BLOCKED** до повышения версии (сейчас 1.0.33/10033 не выше
  установленной) и сверки подписи с установленным приложением; подпись молча не
  менялась.

## 7. Препятствия и вердикт

- **Реальные целевые устройства отсутствуют** (`adb devices` пуст):
  обязательные ручные сценарии на реальной ТВ-приставке и сенсорном
  устройстве не выполнены; T126 **не пройден**, эмулятор не выдаётся за
  реальное устройство.
- **Реальный HTTPS-источник не публиковался**: подписанный пакет в сеть не
  отправлялся; загрузка проверена локальным стендом, рабочий ключ — локальными
  подписанными пакетами. Публикация и проверка реального HTTPS-источника —
  отдельный шаг.
- **AVD API 24 отсутствует** (в SDK установлены образы только API 28/30/31/37):
  `minSdk 24` **не проверен запуском на API 24**; подтверждены только JCA
  API 1+ (`SHA256withRSA`/`RSA`/`X509EncodedKeySpec`), lint NewApi 0 errors и
  прогон на API 28/30/31. API 28 не считается проверкой API 24.
- Повторный live-smoke сайта в закрытии не выполнялся: закрытие меняет только
  `RemoteRules`; live-проверки этапа 6 относятся к той же `rules.json`, а
  автоматическая регрессия финальной сборки пройдена.

**Вердикт: НЕ ГОТОВО к предрелизной приёмке.** T126 не пройден. Причины —
отсутствие проверки T126 на реальных целевых устройствах,
неопубликованный/непроверенный по реальному HTTPS-источнику пакет правил,
непроверенный запуском API 24, а также статус **BLOCKED** для деплоя до
повышения версии и сверки подписи установленного приложения. Кодовая часть
этапа 6, единое правило версий, атомарность записи (включая исправление T122),
проверка рабочего ключа и автоматическая регрессия закрыты. После этого отчёта
работа остановлена; commit/push/тег/релиз/публикация и этап 7 не выполнялись.
