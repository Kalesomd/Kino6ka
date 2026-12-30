# STAGE-6-EVIDENCE — доказательства этапа 6

Обезличенные доказательства проверки правил сайта, рекламных запросов,
подписанного обновления `rules.json` и предрелизной регрессии, включая
закрытие этапа 6 (единое правило версий, проверка рабочего ключа, атомарность
записи). В каталоге нет APK, полных БД, cookie/токенов, закрытых ключей и
пользовательских данных; путь закрытого ключа в материалы не включён.

## Сборка исправления T122 (актуальная)

- Чистая temp-сборка `/private/tmp/stage6t122-final.oJkDDB/android` (без
  `.git`, `build`, `.gradle`, `.kotlin`, `.idea`, `keystore.properties`,
  `local.properties`, `*.iml`).
- **APK:** SHA-256
  `78879e867fb8238b93b07880fd080825cce7b4afa1ef2cf93c891ec989f66131`
  (7 590 023 Б); **androidTest APK:** SHA-256
  `7360ba1266a3a9efe97ca7c37103d58b5cf223588d41101d238e0f565b57e4b3`
  (763 620 Б). Версия 1.0.33/10033, debug-сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
- **JVM:** 87/87. **Инструментальные:** 116/116 на touch API 30 (202.113 с),
  TV API 31 (166.619 с), API 28 (135.938 с); в
  `Stage6RemoteRulesInstrumentedTest` 17 тестов (добавлено 5 сценариев
  отката первого обновления/подтверждения удаления). **Lint:** 0 errors /
  139 warnings. `node --check`, `git diff --check`, исходники temp/дерева:
  141 файл, 0 различий.
- Обновление поверх этапа 5 на API 28 без очистки данных: сохранены SQLite v3,
  favorites, history, material_preferences и настройки; версия/подпись не
  менялись. Одноразовые AVD `Stage6T122_*` удалены.
- Выпуск для деплоя **BLOCKED** до повышения версии и сверки подписи с
  установленным приложением; T126 не пройден. Подробно —
  [protocols/t122-rollback.txt](protocols/t122-rollback.txt).

## Финальная сборка закрытия этапа 6 (до исправления T122)

- Чистая temp-сборка `/private/tmp/stage6c2-final.09iX85/android` (без `.git`,
  `build`, `.gradle`, `.kotlin`, `.idea`, `keystore.properties`,
  `local.properties`, `*.iml`).
- **APK:** SHA-256
  `c02a11d493eaf5bf85a7efaaee2550f1be711f687de46511e296a64af804e009`
  (7 589 587 Б); **androidTest APK:** SHA-256
  `b097a8772b8b1e2ea337a9ea8f13eaaaacff489d1de62360aa5eba25fc9c63a8`
  (758 364 Б). Версия 1.0.33/10033, `minSdk 24`, `targetSdk 36`,
  debug-сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
- **JVM:** 87/87 (0 failures/errors/skipped).
- **Инструментальные:** **111/111** на одноразовых AVD `Stage6C_Touch_API30`
  (Android 11/WebView 91, 148.242 с), `Stage6C_TV_API31` (Android TV
  12/WebView 91, 170.606 с), `Stage6C_API28` (Android 9/WebView 66,
  132.491 с). Добавлены 6 тестов закрытия: 4 сценария в
  `Stage6RemoteRulesInstrumentedTest` (всего 12) и 2 в
  `Stage6WorkingKeyInstrumentedTest`; 105 прежних тестов сохранены.
- **Lint:** 0 errors / 139 warnings. `node --check` (tvkeys.js/uifilter.js),
  `git diff --check` — OK. Исходники temp-сборки и рабочего дерева (android,
  без build/.gradle/.kotlin/.idea) совпадают: 141 файл, 0 различий.
- Реальные ТВ-приставка и сенсорное устройство на момент проверки отсутствуют
  (`adb devices` пуст): **не проверено**, использованы только эмуляторы.

## Протоколы

- [protocols/baseline.txt](protocols/baseline.txt) — исходное состояние до
  изменений: HEAD/версия/подпись, пин `2c304705...`, JVM 77/77, 92/92×3,
  доступность устройств (реальных нет), найденные риски RemoteRules.
- [protocols/site-rules-research.txt](protocols/site-rules-research.txt) —
  живое исследование (touch API 30, гость): главная, поиск, каталог,
  «Матрица», плеер, `/login/`, всплывающие элементы; наблюдаемые рекламные
  URL/DOM-признаки; обоснование каждого изменения rules.json (включая
  `#b-post__prem_holder`, `/j/andt\.js(?:[?#]|$)`, узкий `get2.fun/point` и
  отказ от широких host-блокировок ротации).
- [protocols/remote-rules-trust.txt](protocols/remote-rules-trust.txt) —
  схема доверия, формат подписанного пакета, публичный ключ/отпечаток,
  разрешённые/запрещённые поля, проверки до сохранения, HTTPS/редиректы/
  таймауты/размер, единое правило версий и защита от отката, двухфазная
  атомарная запись с pending/backup, 12-часовой лимит, момент применения,
  локальный стенд и выводы ручного tool.
- [protocols/closure-bundled-version-upgrade.txt](protocols/closure-bundled-version-upgrade.txt) —
  причина дефекта версий, единое правило, протоколы инструментальных тестов
  (APK A bundled 1 → remote v2; APK B bundled 3 → встроенные v3; отказ v2;
  v4 принят и применён на следующем запуске; повреждённый/отсутствующий кэш
  и повтор той же версии с теми же/другими байтами; сбой commit после rename
  с откатом; pending после аварийного завершения) и обновление APK поверх
  этапа 5.
- [protocols/closure-working-key.txt](protocols/closure-working-key.txt) —
  проверка рабочего ключа: совпадение встроенного публичного ключа с
  действующим закрытым, SHA-256 DER публичного ключа, локальные
  непередаваемые пакеты v2 (mutable-маркер принят и применён после
  перезапуска), v3 с critical-полем (отклонён), подмена байта/версии
  (отклонена); только версии, размеры, SHA-256 пакетов/правил, отпечаток
  публичного ключа и результаты; закрытый ключ и его путь не включены.
- [protocols/closure-build-and-tests.txt](protocols/closure-build-and-tests.txt) —
  финальная чистая сборка закрытия, хеши/размеры/подпись, JVM 87,
  111/111×3, lint/node/diff, сравнение исходников и перечень новых проверок.
- [protocols/t122-rollback.txt](protocols/t122-rollback.txt) — исправление T122:
  подтверждение удаления неподтверждённого файла без `.bak`, сохранение
  `pending` и запрет применения при отказе удаления/исключении/оставшемся
  файле, откат при следующем запуске, новые тесты (17 в классе, 116×3),
  сборка и хеши, обновление поверх этапа 5, проверка подписи/версии и статус
  **BLOCKED** для деплоя, T126 не пройден.
- [protocols/build-and-tests.txt](protocols/build-and-tests.txt) — первичная
  сборка этапа 6 до закрытия (историческая: APK `f7aa3931...`, JVM 87,
  105/105×3, lint 0/141); заменена финальной сборкой закрытия выше.
- [protocols/upgrade.txt](protocols/upgrade.txt) — установка финального APK
  `c02a11d4...` поверх принятой сборки этапа 5 `35eb3dee...` на API 28:
  сохранены SQLite v3 (favorites/history/material_preferences), настройки,
  предпочтения.
- `tools/rules_package_tool.py` — воспроизводимый локальный инструмент
  keygen/self-pin/package/verify (openssl; ключи создаются вне репозитория).
- В `android/app/src/androidTest/assets/` для проверки рабочего ключа лежат
  только подписанные пакеты `stage6_working_package_v2.json` и
  `stage6_working_critical_v3.json` (публичные данные пакетов; закрытый ключ
  отсутствует).

## Команды воспроизведения

```bash
# чистая сборка и проверки
cd android
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
  ./gradlew :app:testDebugUnitTest :app:assembleDebug \
  :app:assembleDebugAndroidTest :app:lintDebug

# инструментальные тесты этапа 6 (локальный стенд подписанного обновления)
adb -s "$SERIAL" install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w -r \
  io.github.kalesomd.hdrezka.test/androidx.test.runner.AndroidJUnitRunner
# точечно:
adb -s "$SERIAL" shell am instrument -w -r \
  -e class io.github.kalesomd.hdrezka.Stage6RemoteRulesInstrumentedTest \
  io.github.kalesomd.hdrezka.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$SERIAL" shell am instrument -w -r \
  -e class io.github.kalesomd.hdrezka.Stage6RulesPackageInstrumentedTest \
  io.github.kalesomd.hdrezka.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$SERIAL" shell am instrument -w -r \
  -e class io.github.kalesomd.hdrezka.Stage6WorkingKeyInstrumentedTest \
  io.github.kalesomd.hdrezka.test/androidx.test.runner.AndroidJUnitRunner

# ручной локальный стенд (ключи/пакеты только в temp вне репозитория)
rm -rf /private/tmp/stage6-stand && mkdir -m 700 /private/tmp/stage6-stand
python3 STAGE-6-EVIDENCE/tools/rules_package_tool.py keygen \
  /private/tmp/stage6-stand/private.pem /private/tmp/stage6-stand/public.pem
python3 STAGE-6-EVIDENCE/tools/rules_package_tool.py package \
  android/app/src/main/assets/rules.json /private/tmp/stage6-stand/private.pem \
  2 /private/tmp/stage6-stand/package_v2.json \
  --url https://rules.example/rules-package.json
python3 STAGE-6-EVIDENCE/tools/rules_package_tool.py verify \
  /private/tmp/stage6-stand/package_v2.json /private/tmp/stage6-stand/public.pem
```

## Снимки (обезличенные, гостевая сессия)

| Файл | Что подтверждает |
|---|---|
| [screenshots/touch-live-home.png](screenshots/touch-live-home.png) | Touch API 30: живая главная после фильтрации (поиск/каталог/баннеры без рекламных блоков) |
| [screenshots/touch-live-search.png](screenshots/touch-live-search.png) | Touch API 30: живой поиск «Матрица» (9 результатов) |
| [screenshots/touch-live-catalog.png](screenshots/touch-live-catalog.png) | Touch API 30: живой каталог `/films/` (карточки/постеры загружаются) |
| [screenshots/touch-live-title.png](screenshots/touch-live-title.png) | Touch API 30: живая карточка «Матрица» с плеером/описанием |
| [screenshots/touch-live-login.png](screenshots/touch-live-login.png) | Touch API 30: входной экран `/login/` с формой входа |

## Границы

- Реальные целевые устройства **не проверялись**; T126 не переведён в
  «пройдено». TV live не проводился (только инструментальные тесты TV API 31
  и live touch API 30). T122 исправлен и проверен на эмуляторах; деплой
  заблокирован до повышения версии и сверки подписи установленного приложения.
- Подписанный пакет в реальный URL **не публиковался** и в сеть не
  отправлялся; успешная загрузка по сети проверена локальным стендом
  (ServerSocket + тестовый транспорт + временные ключи), а проверка рабочего
  ключа — локальными подписанными пакетами через локальный `RulesTransport`;
  реальный HTTPS-источник остаётся отдельным шагом.
- Отдельного AVD API 24 нет; `minSdk 24` не проверен запуском на API 24
  (подтверждены только JCA API 1+, lint и прогон на API 28).
- `get2.fun/point` — единственное новое URL-правило, подтверждённое только
  live HTML/VAST-признаком (не перехваченным сетевым запросом): отмечено как
  защитное/неподтверждённое; широкие host-правила для ротации
  (`ad2the.net`, `franeski.net`) не добавлялись.
- T40/T53 и прочие ограничения этапов 4–5 сохраняются; детали —
  `STAGE-5-REPORT.md`, `STAGE-6-REPORT.md`, `STAGE-6-CLOSURE-REPORT.md`.
