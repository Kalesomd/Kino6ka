# RELEASE-CANDIDATE-REPORT — релизный кандидат 1.0.34 (10034)

**Статус:** кандидат **опубликован** как публичный GitHub Release `v1.0.34`
(не draft/prerelease): ветка `release-candidate-1.0.34` отправлена, тег
`v1.0.34` создан; публикация подписанного пакета правил и установка/деплой на
реальные устройства не выполнялись. Реальные устройства не тестировались;
T126 остаётся **не пройденным**. Итог публикации и открытые проверки —
[RELEASE-1.0.34-REPORT.md](RELEASE-1.0.34-REPORT.md).

**Точка сборки:** ветка `release-candidate-1.0.34`, коммит
`61513f6e0c253364aebdcf7203f34eecba778c76`. Материалы кандидата были
зафиксированы коммитом
`4d4e34ae4e7858b6ba04943db070466777456d69`, на котором создан тег `v1.0.34`;
различия с точкой сборки не затрагивают исходники приложения и настройки
сборки.

**Итог:** кандидат подготовлен и опубликован; проверка встроенного обновления,
установка поверх существующего приложения и T126 на реальных устройствах не
выполнены (устройства недоступны), деплой на реальные устройства не
производился. Протокол владельца —
[RELEASE-1.0.34-EVIDENCE/owner-protocol.md](RELEASE-1.0.34-EVIDENCE/owner-protocol.md).

## 1. Git, ветка и состав изменений

Исходная точка: `main` / `028411883fab8aa7c16ee73fa84914317d55e2ba`
(tag `v1.0.33`, `origin/main`), незакоммиченные изменения этапов 1–6 и T122.
История не переписывалась; создана локальная ветка `release-candidate-1.0.34`.

| Коммит | Сообщение | Состав |
|---|---|---|
| `8f1190d` | `feat(android): implement stages 1-6 and T122 fixes` | 83 файла `android/app/src`: исходники, ресурсы, assets, JVM/androidTest, публичные подписанные test fixtures; без ключей |
| `c876794` | `docs: add stage 1-6 reports, evidence, and updated specification` | 288 файлов: README/SPEC, отчёты этапов 1–6, evidence/protocols и скриншоты (макс. файл ~2.1 МБ; всего evidence ~79 МБ) |
| `61513f6e0c253364aebdcf7203f34eecba778c76` | `chore(release): prepare 1.0.34 (10034) release candidate` | `android/app/build.gradle.kts` (10034/1.0.34), README/SPEC (только версия кандидата и правила выпуска) — **точка сборки APK** |

Проверено: рабочее дерево после коммитов чистое; `example/`,
`android-tv-app/`, `keys/`, `keystore.properties`, `local.properties`,
`build/.gradle`, APK и `.DS_Store` не входили в коммиты. Secret-scan по
подготовленным текстовым файлам не нашёл закрытых ключей/паролей/токенов;
в `git ls-files` нет `*.apk`, `*.aab`, `*.jks`, `*.keystore`, `*.db`,
`keystore.properties`, `local.properties`. Материалы кандидата
(`RELEASE-CANDIDATE-EVIDENCE/`, этот отчёт) были зафиксированы коммитом
`4d4e34ae4e7858b6ba04943db070466777456d69` (на нём создан тег `v1.0.34`);
последующие изменения — только документация/отчёт о публикации, исходники и
настройки сборки не менялись.

## 2. Выбранная версия и правила обновления

- На момент подготовки локальные теги и GitHub проверялись: последний
  опубликованный релиз — **v1.0.33** (`versionCode=10033`, ассеты
  `app-release.apk` и `app-release.apk.sha256`), тега `v1.0.34` не было.
- Выбрана версия **1.0.34 / 10034**:
  `versionCode = 1*10000 + 0*100 + 34 = 10034`, `versionName = "1.0.34"`.
  Впоследствии тег `v1.0.34` создан на `4d4e34a...` и опубликован обычный
  GitHub Release https://github.com/Kalesomd/Kino6ka/releases/tag/v1.0.34.
- `Updater.kt` принимает APK только при `archiveCode > BuildConfig.VERSION_CODE`
  и совпадении сертификатов установленного приложения и APK; `isNewer`
  сравнивает semver; SHA-256 читается из `app-release.apk.sha256` как
  `<64 hex>  app-release.apk` и сверяется с фактическим файлом.
- Артефакты `app-release.apk` и `app-release.apk.sha256` опубликованы в
  GitHub Release `v1.0.34`; скачанные ассеты независимо сверены (SHA-256
  совпал, см. `RELEASE-1.0.34-EVIDENCE/protocols/publication.txt`).

## 3. Подписанная release-сборка

Собрана в чистой копии из коммита `61513f6...`:
`/private/tmp/hdrezka-rc-1.0.34-build/android` (получена `git archive`;
`keystore.properties` скопирован только для подписи, ключ и пароль в
Git/evidence не попали). Команда:
`./gradlew :app:testDebugUnitTest :app:assembleDebug
:app:assembleDebugAndroidTest :app:lintDebug :app:assembleRelease` —
BUILD SUCCESSFUL in 51s (127 задач), включая `minifyReleaseWithR8`.

**Локальные артефакты для проверки владельцем:**
- `/private/tmp/hdrezka-rc-1.0.34/app-release.apk`
- `/private/tmp/hdrezka-rc-1.0.34/app-release.apk.sha256`
- `/private/tmp/hdrezka-rc-1.0.34/source-1.0.33-release.apk` (совместимый
  source release 1.0.33 для проверки обновления, см. §5).

| Параметр | Значение |
|---|---|
| applicationId | `io.github.kalesomd.hdrezka` |
| versionName / versionCode | `1.0.34` / `10034` |
| minSdk / targetSdk / compileSdk | 24 / 36 / 37 |
| Размер APK | 1 982 208 Б |
| SHA-256 APK | `b37506d55630f9d021433abd10051c44dbbdee6a972e6685ce3dcd27acca3128` |
| SHA-256 файла `.sha256` | `b37506d55630f9d021433abd10051c44dbbdee6a972e6685ce3dcd27acca3128  app-release.apk` |
| Подпись | APK Signature Scheme v2, 1 signer, RSA-2048 |
| Сертификат DN | `CN=HDrezka TV, OU=Kino6ka, O=Kino6ka, L=Unknown, ST=Unknown, C=XX` |
| Сертификат SHA-256 | `c74a133fad440b814102f83ad4b57bff02c4ad95014697583b97f4fdcfd52caa` |
| R8/ProGuard | `isMinifyEnabled=true`, `isShrinkResources=true`, `mapping.txt` создан |
| Встроенные правила | `assets/rules.json` (3599 Б), canonical pin `0882eb013bffc3c320f02e02b6962eb8eb18bdb030ee30e7dc0bc907fe84f420` |

Независимые проверки: `apksigner verify --verbose --print-certs` — Verifies,
v2=true; `aapt dump badging` — applicationId/10034/1.0.34/minSdk24/targetSdk36,
debuggable отсутствует; `zipalign -c 4` — успешно; `shasum -a 256 -c
app-release.apk.sha256` — OK. APK не добавлен в Git/evidence.

## 4. Чистая сборка, тесты и smoke release APK

- **JVM:** 87/87 (0 failures/errors/skipped).
- **Инструментальные (clean debug/androidTest из коммита 61513f6):**
  116/116 на каждом профиле:
  - touch API 30: повторный полный прогон — 142.230 с (первый полный прогон
    дал 115/116 из-за таймингового сбоя synthetic-теста
    `Stage3ErrorUiInstrumentedTest.lateCards...` «initial classification:
    null»; точечный повтор 6/6 — 25.366 с, затем полный 116/116);
  - TV API 31 — 178.599 с;
  - API 28 — 136.084 с.
- **Lint:** 0 errors / 139 warnings (`lintDebug`, `lintVitalRelease` прошёл).
  `node --check` (tvkeys.js/uifilter.js), `git diff --check` — OK.
- **Release smoke (именно минифицированный release APK, touch API30,
  чистая установка):** запуск Status ok; живая главная после фильтра;
  «Версия 1.0.34» в меню; поиск `matrix` (история поиска + выдача
  «Матрица»); каталог «Фильмы»; карточка «Матрица» с PlayerJS-плеером
  `0:00 / 2:16:42`; перевод «Оригинал (+субтитры)», нативный диалог субтитров
  (выбран English), «В избранное»→«Убрать из избранного»; воспроизведение
  создало SQLite v3 (history card:films:id:981, translator=238, subtitle
  `en|English`, material_preferences `pjs:english/English/en`); настройка
  «Фон субтитров: Тёмный» сохранена в prefs; повторный запуск стабилен,
  «Продолжить» появляется в меню. В logcat нет FATAL процесса приложения;
  встроенный `rules.json` присутствует и его canonical pin совпадает.
  Снимки — `RELEASE-CANDIDATE-EVIDENCE/screenshots/release-*.png`.

## 5. Обновление на эмуляторе и сохранность данных

**Совместимый source release 1.0.33** (собран из коммита `c876794` до
повышения версии, тот же release-сертификат `c74a...`; SHA-256
`d2f05eed408b763385a820c1b44807fa6c5bcce637d0114f684e740fdf185aa4`,
versionCode 10033): установлен на чистый одноразовый touch API30. Штатными
действиями UI созданы избранное («Матрица»), история (просмотр ~29 c,
«Оригинал (+субтитры)», субтитры English), material preference и настройка
`subtitle_background=dark`. Кандидат установлен поверх **без очистки данных**
(`adb install -r -t app-release.apk` → Success): versionCode/Name
10034/1.0.34; до/после совпали SQLite `user_version=3`,
favorites=card:films:id:981, history
(card:films:id:981, translator=238/Оригинал (+субтитры), subtitle=en|English,
time_sec=29, duration_sec=8201), material_preferences
(/films/fiction/981-matrica-1999-latest.html, pjs:english/English/en) и
prefs (`subtitle_background=dark`, `last_mirror`). Данные не потеряны.

**Legacy-миграция из локального published-tag release 1.0.33** (файл
`android/app/build/outputs/apk/release/app-release.apk`, SHA-256
`0ec4fbd6...`, сертификат тот же `c74a...`, versionCode 10033): на чистом
touch API30 штатным воспроизведением создан `hdrezka_resume.xml` (запись
«Матрица», content_id 981, translator 56, time 11, duration 8201) и
`last_mirror`. После установки кандидата поверх без очистки создана SQLite
`hdrezka_library.db` `user_version=3`, запись history перенесена
(`card:films:id:981`, translator=56, time_sec=11, duration_sec=8201,
`updated_at` сохранён), legacy `hdrezka_resume.xml` очищен после
подтверждённой миграции, `last_mirror` сохранён. (В старом published-tag
1.0.33 нет SQLite/избранного/material prefs — их сохранность проверена в
сценарии с source release 1.0.33 выше.)

**Проверка Updater/обновления локально (без GitHub Release):**
- SHA-256 формат валиден; фактический хеш совпадает; подмена hex-символа →
  проверка SHA-256 FAILED;
- правило версий: 10033 < 10034 (новее — допускается), равный 10034
  отклоняется (`archiveCode <= BuildConfig.VERSION_CODE`), старый 10033
  отклоняется;
- на эмуляторе API28 с установленным кандидатом 10034:
  `install -r` старого source 1.0.33 → `INSTALL_FAILED_VERSION_DOWNGRADE`;
  `install -r` debug APK 10034 (чужой сертификат `78b3...`) →
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match`;
  кандидат 10034 поверх source 1.0.33 (тот же сертификат) устанавливается
  успешно.

## 6. Матрица совместимости известных APK

Полная таблица — [RELEASE-CANDIDATE-EVIDENCE/compatibility-matrix.md](RELEASE-CANDIDATE-EVIDENCE/compatibility-matrix.md).

| APK | Версия | Сертификат SHA-256 | Совместимость с кандидатом |
|---|---|---|---|
| release 1.0.33 (published tag, локальный файл) | 1.0.33/10033 | `c74a133f...fdcfd52caa` | подпись совместима, версия ниже; проверено обновление/миграция |
| source release 1.0.33 (коммит c876794) | 1.0.33/10033 | `c74a133f...fdcfd52caa` | подпись совместима, версия ниже; проверено сохранение SQLite/данных |
| HDrezka-TV-1.0.0.apk / 1.0.1.apk | 1.0.0/10000, 1.0.1/10001 | `2aa6d6f7...7e3be7c1` | **несовместимы по подписи**; обновление поверх невозможно |
| debug APK кандидата | 1.0.34/10034 | `78b334dc...5db553f6` | **несовместим** (Android Debug); не публиковать |
| release-кандидат 1.0.34 | 1.0.34/10034 | `c74a133f...fdcfd52caa` | эталон; SHA-256 `b37506d5...acca3128` |
| приложение на реальных устройствах | **неизвестно** | **неизвестно** | не подтверждено; требуется чтение сертификата до обновления |

При несовпадении подписи на реальном устройстве обновление поверх
**невозможно**; удаление приложения не является обычным путём обновления
(ведёт к потере локальных данных и требует отдельного решения владельца).
Ключ подписи молча не менялся; debug APK не подменяет release.

## 7. Краткий протокол проверки после разрешённого деплоя (не разрешение)

1. **Сначала только чтение установленного приложения, без изменения данных:**
   - `adb shell dumpsys package io.github.kalesomd.hdrezka` — зафиксировать
     `versionCode`, `versionName`, `applicationId`;
   - `adb shell pm path io.github.kalesomd.hdrezka`, извлечь установленный
     `base.apk` (read-only) и выполнить
     `apksigner verify --print-certs base.apk` — сверить отпечаток
     сертификата с `c74a133fad440b814102f83ad4b57bff02c4ad95014697583b97f4fdcfd52caa`
     и убедиться, что версия кандидата 10034 выше установленной.
   - **Только при совпадении подписи и корректной версии** допускается
     обновление поверх (`adb install -r` соответствующего релиза или
     системный установщик) без очистки данных. При несовпадении — **STOP**:
     не менять подпись, не удалять приложение; представить владельцу варианты
     перехода (остаться на текущей версии; отдельная согласованная миграция с
     резервным копированием/экспортом данных, поскольку uninstall стирает
     данные).
2. **После разрешённой установки обновления на ТВ-приставке и сенсорном
   устройстве:** проверить запуск, сохранность библиотеки/истории/избранного/
   настроек/предпочтений, пульт и касание, поиск, каталог, карточку, плеер,
   «Продолжить», озвучки/субтитры, таймер, автопереход и зеркала. Признаки
   блокировки: отказ установки, потеря данных, падение/зависание, неработающие
   основные сценарии.
3. **Настоящий HTTPS-источник подписанного пакета правил — отдельно, только
   после разрешённой публикации пакета:** опубликовать пакет по HTTPS URL из
   `assets/rules.json` с version выше встроенной/установленной; проверить
   получение, принятие и применение на следующем запуске, отображение
   версии/даты в «О приложении», а также отказ старой/подменённой/критической
   версии с сохранением прежнего кэша.
4. **Диагностика при блокировке (без cookie, токенов, закрытых ключей):**
   модель/версия Android/WebView, applicationId/versionCode/versionName,
   SHA-256 APK и отпечаток сертификата, версия/`rulesSha256` пакета правил,
   публичный отпечаток ключа проверки, результат/код ошибки, отфильтрованный
   logcat `RemoteRules` без query/cookie, скриншоты без персональных данных,
   только агрегированные счётчики БД (не полную БД).

## 8. Открытые блокировки и неподтверждённые условия

- **Подпись установленного приложения на реальных устройствах неизвестна** —
  фактическое обновление реальных устройств не подтверждено; до чтения
  сертификата деплой **BLOCKED**.
- **T126 не пройден**: реальные ТВ-приставка и сенсорное устройство не
  тестировались (в рамках задания запрещены; проверка возможна после
  разрешённого деплоя обновлением установленного приложения). TV live на
  release APK не проводился.
- **Настоящий HTTPS-источник правил не публиковался**; проверка подписанного
  пакета из сети остаётся отдельным шагом.
- Отдельного AVD API 24 нет; `minSdk 24` подтверждён JCA API 1+, lint и
  прогонами API 28/30/31, но не запуском на API 24.
- Публикация APK 1.0.34, ветки `release-candidate-1.0.34`, тега `v1.0.34` и
  GitHub Release выполнена; публикация пакета правил и установка/деплой на
  реальные устройства не выполнялись. Встроенное обновление и T126 на
  реальных устройствах не проверены (устройства недоступны).

Доказательства и протоколы — [RELEASE-CANDIDATE-EVIDENCE/README.md](RELEASE-CANDIDATE-EVIDENCE/README.md).
