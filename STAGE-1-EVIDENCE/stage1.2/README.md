# Доказательства этапа 1.2

Сенсорный AVD `Stage12Touch`: API 30, `google_apis`, arm64-v8a, 800×454, плотность 240, WebView 91.0.4472.114, Gboard, серийник `emulator-5556` (после проверок остановлен и удалён). Приложение C — `com.raccoon.hdrezkav2` 0.5.2, фильм «Матрица» и сериал «Во все тяжкие» (озвучка «Оригинал (+субтитры)», серии S01E01–S01E03).

| Файл | Что подтверждает |
|---|---|
| `C12-player-matrix.png` | C: `PlayerActivity` успешно запущен и воспроизводит «Матрицу» (1080p, 02:16:41); верхняя панель с кнопками скорости/качества/таймера/масштаба/блокировки и PiP. |
| `C12-player-bb.png` | C: плеер «Во все тяжкие» с кнопкой «Русский» (субтитры), кнопками «Предыдущая/Следующая серия» и выбором качества 1080p. |
| `C12-subtitle-menu.png` | C: меню «Субтитры» с дорожками «Выключено / Русский / Українська / English» и кнопкой «Ок». |
| `C12-subtitle-ru.png` | C: выбранная русская дорожка реально рисует субтитр на экране («Ну так, Хайль Гитлер, зашибись.») на полупрозрачном фоне. |
| `C12-sleep-timer-panel.png` | C: панель «Таймер сна» — быстрый выбор 15/30/45/60/90 мин, «В конце фильма», точное время. |
| `C12-sleep-timer-countdown.png` | C: после установки 5 мин показывается «Осталось: 04:54»; по истечении таймера (в фоне, после HOME) `PlayerActivity` удалён из task stack. |
| `C12-pip-active.png` | C: PiP-окно поверх MainActivity, `mLastReportedPictureInPictureMode=true`. |
| `C12-pip-expanded.png` | C: раскрытое PiP-окно с системными контролами (настройки, закрытие X, развернуть, наушники/только звук). |
| `C12-external-player-chooser.png` | C: после выбора качества 360p и подтверждения открывается системный chooser `ACTION_VIEW` («Открыть видео с помощью»: Photos, RezkaTV). |
| `C12-next-episode.png` | C: ручной переход на следующую серию; в UI 00:05 / 48:04, в Room `last_watched` → «Сезон 1 - Серия 2», `video_position` 64623812 = 4933 мс. |
| `C12-autoplay-next.png` | C: автопереход после конца S01E02; в UI 00:08 / 48:02, в Room `last_watched` → «Сезон 1 - Серия 3», `video_position` 64623813 = 4646 мс. |

Текстовые проверки (выполнялись через `adb`/`sqlite3` на этом же AVD, без сохранения в PNG):
- `DownloadManager`-подобная загрузка C: после нажатия иконки «Скачать» появилось уведомление «Загрузка: Матрица.mp4» (канал `hdrezka_downloader`), в `/sdcard/Download/HDRezka/` создан `.pending-…-Матрица.mp4`, прогресс в уведомлении вырос до 74%, в Room `downloads.status=DOWNLOADING`, `progress=30` и далее.
- Room C (`/data/data/com.raccoon.hdrezkav2/databases/hdrezka_database.db`): `last_watched` и `video_position` обновляются по сериям (S01E01 64623811 = 49638 мс, S01E02 64623812 = 2882804 мс, S01E03 64623813 = 4646 мс); `search_history` содержит запросы `Matrix`, `Breaking BadMatrix`, `Breaking` с `profileId=1`.
- `dumpsys notification` C: канал `hdrezka_downloader`, заголовок «Загрузка: Матрица.mp4», текст «74% • 1.4 МБ/с».
- `dumpsys activity`/`dumpsys audio` C: после HOME воспроизведение ставится на паузу (`state:paused`), а через 5 минут таймер сна в фоне закрывает `PlayerActivity` (`Activities=[MainActivity]`).
