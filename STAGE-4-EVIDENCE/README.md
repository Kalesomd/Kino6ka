# STAGE-4-EVIDENCE — доказательства этапа 4

Краткие обезличенные доказательства проверок этапа 4 (таймер сна, автопереход
серий, ручные «Следующая/Предыдущая», совместимость с историей). В каталоге нет
APK, полных БД, файлов ключей/подписи, cookie, токенов и больших логов.
Использованы только гостевые/синтетические данные; реальный аккаунт не
использовался, вход не выполнялся.

## Актуальная финальная сборка (после закрытия замечаний этапа 4)

- Финальный APK: SHA-256
  `f729f1c8ab79ce3c8138dc3da067220494a1378e3de52b240ac163ed8b35d545`
  (7 500 655 Б); androidTest APK: SHA-256
  `7ffce3222ad8687ece20a6e3339bef732b83f181267be8d58190d30196474e9e`
  (693 753 Б). Версия 1.0.33/10033; debug-сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
- Сборка `/tmp/stage4c-final.qo3Npq/android`: 69 JVM-тестов (0 сбоев),
  **66/66** инструментальных на `Stage4C_TV_API31` (Android TV 12 / WebView
  91.0.4472.114), `Stage4C_Touch_API30` (Android 11 / WebView 91.0.4472.114),
  `Stage4C_API28` (Android 9 / WebView 66.0.3359.158); lint 0 errors/131
  warnings; `node --check` OK.
- [protocols/closure-build-and-tests.txt](protocols/closure-build-and-tests.txt) —
  новая сборка, хеши, 69 JVM, 66/66 × 3 профиля, 7 новых инструментальных
  тестов и сводка изменений.
- [protocols/closure-live.txt](protocols/closure-live.txt) — live на новом
  финальном APK (touch): фильм «Матрица» с «До конца» (очистка таймера/badge,
  сообщение, finished-запись фильма, без перехода); подтверждённый переход
  S01E01→S01E02 (TVShows, finished S01E01); `resumeEnabled=false` (переход без
  записей history/cards); приоритет таймера «До конца» над автопереходом.
- Снимки закрытия:
  [screenshots/closure-touch-film-timer-end-badge.png](screenshots/closure-touch-film-timer-end-badge.png),
  [screenshots/closure-touch-film-timer-end-after.png](screenshots/closure-touch-film-timer-end-after.png).

## Протоколы первичного этапа 4 (сохранены как история)

- [protocols/baseline.txt](protocols/baseline.txt) — исходное состояние до
  изменений: HEAD, версия 1.0.33/10033, SHA-256 базового APK
  `73875894...`, 63 JVM-теста, 45/45 инструментальных на трёх профилях,
  lint 126 warnings/0 errors, исходная проверка сайта (ended, site autoswitch,
  DOM серий/сезонов, HOME, трейлер/реклама).
- [protocols/build-and-tests.txt](protocols/build-and-tests.txt) — первичная
  финальная сборка `/tmp/stage4-final.U75Bnn/android` (до закрытия замечаний):
  APK SHA-256
  `34c628524bae4d8ab7b9476fe03ac376397e28f9026c6ad796ca633cb5818baa`
  (7 819 391 Б), test APK `a0f9dff7...` (776 212 Б), 68 JVM-тестов,
  **59/59** инструментальных на TV API 31, touch API 30 и API 28,
  lint 0 errors/131 warnings, `node --check` OK.
- [protocols/site-research.txt](protocols/site-research.txt) — фактическое
  поведение живого сайта: `autoswitch=1` и собственный 10-секундный
  `#play-next-episode`, переход только внутри списка сезона; DOM
  `.b-simple_episode__item[data-season_id][data-episode_id]`, сезоны
  `data-tab_id`, переводы `data-translator_id`; ручной клик сайта; трейлер в
  отдельном YouTube iframe; реклама блокируется AdBlocker; HOME/возврат;
  работа prompt-fallback WebBridge на API 28.
- [protocols/live-auto-next-timer-end-final.txt](protocols/live-auto-next-timer-end-final.txt) —
  live на **финальном APK** (touch): автопереход S01E01 → S01E02 (один переход,
  перевод TVShows сохранён, S01E01 finished), таймер «До конца» через UI
  (автопереход заблокирован, таймер снят), DOM последнего сезона.
- [protocols/live-timer-ui.txt](protocols/live-timer-ui.txt) — реальный
  отсчёт пресета 5 минут на touch (5:00 → пауза/снятие таймера), HOME и возврат,
  холодный запуск с просроченным дедлайном, TV-пульт (настройки автоперехода,
  меню «Плеер», установка 15 минут и отмена «Выключено», ручные next/prev).
- [protocols/live-t53-t55.txt](protocols/live-t53-t55.txt) — доступные live-части
  T53 (Матрица 10:00 → «Продолжить» с откатом 3 с → 597.15 с) и T55
  (выключение «Продолжить» при активном видео: запись остановлена, пункты
  скрыты, после включения данные/пункты вернулись).

Примечание: live-сеансы из `live-timer-ui.txt` и `live-t53-t55.txt` выполнены на
сборочном кадре `b9195343...`, отличающемся от первичного APK 34c62852... только
текстом одной строки ошибки и условным отступом диалогов с менее чем 5 строками;
на первичном финальном APK были повторены live-проверки автоперехода и таймера
«До конца» (`live-auto-next-timer-end-final.txt`) и 59/59 инструментальных
тестов. После закрытия замечаний актуальны сборка f729f1c8... и протоколы
`closure-build-and-tests.txt` / `closure-live.txt` (66/66 тестов на трёх
профилях).

## Снимки

| Файл | Что подтверждает |
|---|---|
| [screenshots/touch-player-menu.png](screenshots/touch-player-menu.png) | Touch: нативное меню «Плеер» с «Следующая серия», «Предыдущая серия» и «Таймер сна» |
| [screenshots/touch-timer-5min-badge.png](screenshots/touch-timer-5min-badge.png) | Touch: пресет 5 минут, badge «Таймер: 5 мин · 04:50», видео играет |
| [screenshots/touch-timer-5min-after.png](screenshots/touch-timer-5min-after.png) | Touch: после 5 минут видео на паузе (6:31), badge снят |
| [screenshots/touch-timer-end-badge-final.png](screenshots/touch-timer-end-badge-final.png) | Финальный APK touch: «Таймер: до конца» и сообщение «Таймер сна: до конца фильма/серии» |
| [screenshots/touch-timer-end-after-final.png](screenshots/touch-timer-end-after-final.png) | Финальный APK touch: после ended — «Таймер сна: просмотр завершён», следующая серия не открыта |
| [screenshots/touch-home-after-timer.png](screenshots/touch-home-after-timer.png) | Touch: после HOME и возврата истёкший таймер оставил видео на паузе |
| [screenshots/touch-resume-t53.png](screenshots/touch-resume-t53.png) | T53 live: «Продолжить» Матрица после паузы на 10:00, откат 3 с |
| [screenshots/touch-t55-resume-off.png](screenshots/touch-t55-resume-off.png) | T55 live: при выключенной функции скрыты «Продолжить»/«История» |
| [screenshots/tv-player-dialog.png](screenshots/tv-player-dialog.png) | TV API 31: меню «Плеер» с «Следующая серия» и «Таймер сна», все пункты видны |
| [screenshots/tv-settings-auto-next.png](screenshots/tv-settings-auto-next.png) | TV API 31: строки «Автопереход к следующей серии» и «Автопереход через сезон» |
| [screenshots/tv-timer-badge-15min.png](screenshots/tv-timer-badge-15min.png) | TV API 31: таймер 15 минут, badge «Таймер: 15 мин · 15:00» и сообщение |
| [screenshots/tv-timer-off.png](screenshots/tv-timer-off.png) | TV API 31: после выбора «Выключено» таймер и badge сняты |
| [screenshots/tv-manual-next.png](screenshots/tv-manual-next.png) | TV API 31: ручной переход «Следующая серия» на S01E02 |
| [screenshots/closure-touch-film-timer-end-badge.png](screenshots/closure-touch-film-timer-end-badge.png) | Финальный APK f729... touch: фильм «Матрица», badge «Таймер: до конца», видео играет |
| [screenshots/closure-touch-film-timer-end-after.png](screenshots/closure-touch-film-timer-end-after.png) | Финальный APK f729... touch: после ended фильма — сообщение «Таймер сна: просмотр завершён», badge снят, видео завершено |
