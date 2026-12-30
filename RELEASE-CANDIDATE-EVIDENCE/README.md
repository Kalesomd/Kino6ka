# RELEASE-CANDIDATE-EVIDENCE — кандидат 1.0.34 (10034)

Обезличенные материалы подготовки подписанного релизного кандидата
`io.github.kalesomd.hdrezka` 1.0.34/10034. В каталоге нет APK, полных БД,
cookie/токенов, закрытых ключей, `keystore.properties` и паролей; путь и
содержимое ключа не включены. Материалы фиксируют состояние до публикации;
фактическая публикация 1.0.34 выполнена — см.
[RELEASE-1.0.34-REPORT.md](../RELEASE-1.0.34-REPORT.md) и
[RELEASE-1.0.34-EVIDENCE/README.md](../RELEASE-1.0.34-EVIDENCE/README.md).

## Итог

- **Точка сборки:** локальный коммит
  `61513f6e0c253364aebdcf7203f34eecba778c76` ветки
  `release-candidate-1.0.34`.
- **Версия:** 1.0.34 / 10034 (`1*10000+0*100+34`); последний
  опубликованный релиз — v1.0.33 (10033), тега v1.0.34 нет; будущий тег
  v1.0.34 не создавался.
- **Release APK:** SHA-256
  `b37506d55630f9d021433abd10051c44dbbdee6a972e6685ce3dcd27acca3128`,
  1 982 208 Б; сертификат
  `c74a133fad440b814102f83ad4b57bff02c4ad95014697583b97f4fdcfd52caa`
  (совпадает с локальным release 1.0.33); R8/ProGuard включён.
- Локальные артефакты: `/private/tmp/hdrezka-rc-1.0.34/app-release.apk`,
  `/private/tmp/hdrezka-rc-1.0.34/app-release.apk.sha256`.
- **Проверки:** чистая сборка из commit 61513f6 (51 с, 127 задач);
  JVM 87/87; инструментальные 116/116 на touch API30, TV API31, API28;
  lint 0 errors/139 warnings; `node --check`, `git diff --check` — OK.
- **Release smoke:** чистый запуск минифицированного APK на touch API30:
  главная, поиск, каталог, карточка, плеер, встроенные правила/фильтр,
  избранное, история/«Продолжить», озвучка/субтитры, настройки; падений
  процесса приложения нет; версия/сертификат установленного APK совпадают.
- **Обновление на эмуляторе:** source release 1.0.33 (тот же сертификат)
  → кандидат 1.0.34 без очистки данных: SQLite v3, избранное, история,
  настройки и material_preferences сохранены; также проверена миграция
  legacy `hdrezka_resume.xml` из локального published-tag release 1.0.33.
- **Проверка Updater локально:** старая/равная версия отклоняются по
  правилу `archiveCode <= VERSION_CODE`; неверный SHA-256 отклоняется;
  чужая подпись отклоняется (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`); кандидат
  с корректными параметрами проходит и устанавливается поверх 1.0.33.
- **Вердикт:** **кандидат готов к решению о деплое** (сам деплой не
  выполнялся и остаётся **BLOCKED** до сверки подписи установленного
  приложения на реальных устройствах, T126 и настоящего HTTPS-источника).

## Протоколы

- [protocols/git-composition.txt](protocols/git-composition.txt) — ветка,
  коммиты, состав изменений, исключения, secret-scan и чистота дерева.
- [protocols/build-and-tests.txt](protocols/build-and-tests.txt) — чистая
  сборка из коммита, JVM, полный инструментальный набор ×3, lint, node/diff,
  включая примечание о тайминговом повторе touch-прогона.
- [protocols/release-apk.txt](protocols/release-apk.txt) — release APK,
  SHA-256/размер/сертификат/версия/minSdk/targetSdk, R8, zipalign, встроенные
  правила и локальные артефакты.
- [protocols/release-smoke.txt](protocols/release-smoke.txt) — проверка именно
  минифицированного release APK на чистом touch API30 (UI, плеер, данные,
  настройки, правила, отсутствие падений).
- [protocols/update-and-preservation.txt](protocols/update-and-preservation.txt) —
  обновление 1.0.33→1.0.34 без очистки, сохранение SQLite/избранного/истории/
  настроек/material prefs, legacy-миграция и проверка Updater/подписи/хеша.
- [compatibility-matrix.md](compatibility-matrix.md) — матрица известных APK
  по applicationId/версии/сертификату и статус реальных устройств.

## Снимки (обезличенная гостевая сессия)

| Файл | Что подтверждает |
|---|---|
| [screenshots/release-menu-version-1.0.34.png](screenshots/release-menu-version-1.0.34.png) | Меню release APK: «Версия 1.0.34» |
| [screenshots/release-home.png](screenshots/release-home.png) | Живая главная release APK после фильтрации |
| [screenshots/release-search.png](screenshots/release-search.png) | Поиск `matrix` и выдача «Матрица» |
| [screenshots/release-catalog.png](screenshots/release-catalog.png) | Каталог «Фильмы» |
| [screenshots/release-card-player.png](screenshots/release-card-player.png) | Карточка «Матрица» с PlayerJS-плеером |
| [screenshots/release-translation-cc.png](screenshots/release-translation-cc.png) | Выбранный перевод и кнопка субтитров CC |
| [screenshots/release-settings.png](screenshots/release-settings.png) | Настройки в боковом меню release APK |
| [screenshots/update-after-1.0.34.png](screenshots/update-after-1.0.34.png) | После обновления: версия 1.0.34 и «Продолжить» с сохранённой историей |

## Границы и блокировки

- Реальные ТВ-приставка и сенсорное устройство не тестировались; подпись
  установленного на них приложения **неизвестна** до чтения сертификата.
  T126 **не пройден**; протокол после разрешённого деплоя — в
  `RELEASE-CANDIDATE-REPORT.md`.
- Настоящий HTTPS-источник правил не публиковался; проверка подписанного
  пакета из сети остаётся отдельным шагом после разрешённой публикации.
- TV live на release APK не проводился (только инструментальные тесты TV API31
  на debug и live smoke touch API30 на release); отдельного AVD API24 нет,
  minSdk 24 запуском на API24 не проверялся.
- На момент подготовки кандидата push/тег/GitHub Release не выполнялись; затем
  релиз 1.0.34 опубликован (см. `RELEASE-1.0.34-REPORT.md`). Публикация правил
  и установка/деплой на реальные устройства не выполнялись.
