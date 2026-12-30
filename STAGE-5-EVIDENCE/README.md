# STAGE-5-EVIDENCE — доказательства этапа 5

Краткие обезличенные доказательства проверок этапа 5 (реальные качество,
озвучка и субтитры; предпочтения по материалу; стили обоих слоёв субтитров).
В каталоге нет APK, полных БД, файлов ключей/подписи, cookie, токенов и больших
логов. Использованы только гостевые/синтетические данные; реальный аккаунт не
использовался, вход не выполнялся.

## Финальная сборка (после закрытия: дубль ID озвучки)

- Чистая temp-сборка закрытия `/private/tmp/stage5c-final.iZbjWG/android` (без
  `.git`, `build`, `.gradle`, `.kotlin`, `.idea`, `keystore.properties`,
  `local.properties`).
- APK: SHA-256
  `35eb3deee7fb700e6785a1204f7cd6d794e616ce3cf2762bdbdd0412db4c6acb`
  (7 570 239 Б); androidTest APK: SHA-256
  `d0069c023c8495ddf776c3fe82ccd1fa8f5e02dccd09a8dcf671ff4177eb37a3`
  (723 985 Б). Версия 1.0.33/10033, `minSdk 24`, debug-сертификат
  `78b334dc8612d3956416499986d87b0931c9eb55b06bf4f53b75bb925db553f6`.
- JVM: **77/77**. Инструментальные: **92/92** на `Stage5_Touch_API30`
  (Android 11/WebView 91), `Stage5_TV_API31` (Android TV 12/WebView 91) и
  `Stage5_API28` (Android 9/WebView 66). Lint: 0 errors / 140 warnings.
  `node --check`, `git diff --check` — OK.
- [protocols/closure-build-and-tests.txt](protocols/closure-build-and-tests.txt) —
  чистая сборка закрытия, хеши, 77 JVM, 92/92 × 3 профиля, новые тесты дубля ID
  (Activity+JS-мост, WebView), JVM-правила, статические проверки.
- [protocols/closure-live-duplicate-translator.txt](protocols/closure-live-duplicate-translator.txt) —
  live «Матрица»: «Гоблин» ↔ «Гоблин (реж. версия)» с одним id=80, сохранение
  пары id+название, позиция/пауза, повторное открытие; smoke финального APK.
- [protocols/upgrade.txt](protocols/upgrade.txt) — обновление поверх принятой
  сборки этапа 4 `f729f1c8...`: БД v2→v3, избранное/история/настройки сохранены,
  `material_preferences` создана (дополнено повтором на финальном APK закрытия).

### История: сборка до закрытия

- `/private/tmp/stage5-final.SvvZLz/android`, APK SHA-256
  `23806ab73a321a58e7e7f8c42c430a72b816e8858645c8a7ba3103538d8d0c8d`
  (7 565 843 Б), androidTest APK
  `fa05489515ef754908cd10d4fb2016178650e6566272904cfe8d119cda99db13`
  (718 489 Б); JVM 74/74, инструментальные 85/85 × 3 профиля.
- [protocols/build-and-tests.txt](protocols/build-and-tests.txt) — команды,
  хеши, тесты, разбор покрытия FR-20/FR-21 и T40/T53/T110 до закрытия.

## Протоколы

- [protocols/baseline.txt](protocols/baseline.txt) — исходное состояние до
  изменений и повтор baseline 66/66 на трёх профилях.
- [protocols/site-research.txt](protocols/site-research.txt) — фактическое
  поведение сайта: реальные `qualities`/`subtitles`, 23 перевода «Матрицы»
  (включая дубль id 80), отсутствие дорожек у «Дубляжа», DOM-слой PlayerJS
  `#pjs_cdnplayer_subtitle`, меню `[f2id]`/`pjs-cdnplayer-active-menu`,
  `video.textTracks.length=0`, сохранение выбора субтитров сайтом в
  `localStorage.pljssubtitle`.
- [protocols/closure-live-duplicate-translator.txt](protocols/closure-live-duplicate-translator.txt) —
  live-проверка дубля id=80 на «Матрице» (touch API 30, гость) и smoke
  финального APK закрытия.
- [protocols/live.txt](protocols/live.txt) — live на touch/TV: реальные диалоги
  перевода/качества/субтитров; ручные выборы и сохранение по каноническому пути;
  применение после перезагрузки; автоприменение выключено/включено; язык по
  умолчанию; стили 150%/dark и 75%/light на реальном DOM-слое; fullscreen;
  T53-часть «Продолжить» с 42:10 (откат 3 c → 42:07.91, перевод 238,
  качество 1080p, субтитры English); smoke финального APK.
- [protocols/upgrade.txt](protocols/upgrade.txt) — сохранение данных при
  обновлении поверх этапа 4.

## Снимки

| Файл | Что подтверждает |
|---|---|
| [screenshots/touch-subtitles-empty.png](screenshots/touch-subtitles-empty.png) | Touch: у перевода «Дубляж» без дорожек диалог содержит только «Без субтитров» |
| [screenshots/touch-translator-dialog.png](screenshots/touch-translator-dialog.png) | Touch: реальные переводы с читаемыми названиями без ID, активный отмечен |
| [screenshots/touch-translator-duplicate-80-dialog.png](screenshots/touch-translator-duplicate-80-dialog.png) | Touch: в живом диалоге «Матрицы» два разных перевода «Гоблин» и «Гоблин (реж. версия)» с одним `data-translator_id=80` |
| [screenshots/touch-translator-duplicate-80-active-first.png](screenshots/touch-translator-duplicate-80-active-first.png) | Touch: активным отмечен «Гоблин» (id=80), рядом «Гоблин (реж. версия)» (id=80) |
| [screenshots/touch-translator-duplicate-80-dialog-final.png](screenshots/touch-translator-duplicate-80-dialog-final.png) | Финальный APK закрытия: живой диалог с двумя вариантами id=80 до выбора второго |
| [screenshots/touch-translator-duplicate-80-active-second-final.png](screenshots/touch-translator-duplicate-80-active-second-final.png) | Финальный APK закрытия: активным отмечен «Гоблин (реж. версия)» (id=80) рядом с «Гоблин» (id=80) |
| [screenshots/touch-subtitles-dialog.png](screenshots/touch-subtitles-dialog.png) | Touch: «Без субтитров» + все дорожки PlayerJS (Русский/Українська/English), активная отмечена |
| [screenshots/touch-quality-dialog-live.png](screenshots/touch-quality-dialog-live.png) | Touch: реальные качества текущего видео (480p/720p/•1080p; выше 360p/Ultra при прокрутке) |
| [screenshots/touch-settings-subtitles-quality.png](screenshots/touch-settings-subtitles-quality.png) | Touch: новые строки настроек качества и субтитров, переключение размера |
| [screenshots/touch-settings-subtitles-150-dark.png](screenshots/touch-settings-subtitles-150-dark.png) | Touch: размер 150%, фон «Тёмный», автоприменение и язык по умолчанию |
| [screenshots/touch-fullscreen-subtitles-light.png](screenshots/touch-fullscreen-subtitles-light.png) | Touch: fullscreen, английский субтитр с включёнными 75%/light стилями |
| [screenshots/touch-continue-42-10.png](screenshots/touch-continue-42-10.png) | Touch: «Продолжить: Матрица · 42:10» после сохранения позиции с предпочтениями |
| [screenshots/touch-resume-t53-42-10.png](screenshots/touch-resume-t53-42-10.png) | Touch T53: после «Продолжить» 42:08 на видео, английский субтитр, перевод 238, 1080p |
| [screenshots/tv-quality-settings-dialog.png](screenshots/tv-quality-settings-dialog.png) | TV API 31: D-pad-диалог настроек качества (Авто/Лучшее/1080p/720p/480p/360p) |
| [screenshots/tv-subtitle-language-dialog.png](screenshots/tv-subtitle-language-dialog.png) | TV API 31: D-pad-диалог языка субтитров (Выключено/Русский/Українська/English) |
| [screenshots/tv-quality-dialog-real.png](screenshots/tv-quality-dialog-real.png) | TV API 31: реальный диалог качества текущего видео (360p/•480p/720p/1080p/1080p Ultra Premium) |

## Границы

- На живом сайте `video.textTracks.length=0`: нативные `<track>`/`video::cue`
  проверены синтетическими WebView/Activity-тестами; live проверены DOM-слой
  PlayerJS и наличие правила `video::cue`.
- Другие зеркала в гостевой сессии недоступны (`.fi` — вход, `.ag` — редирект);
  применение предпочтения на другом зеркале проверено Activity-тестом по
  каноническому пути.
- Отсутствующая сохранённая озвучка/дорожка, неизвестный формат качества,
  пустой/неполный API, отмена/запоздалый ответ проверены тестами; live-часть
  T103/T105/T108/T40 ограничена сценариями из `protocols/live.txt`.
- Дубль ID озвучки (живые «Гоблин»/«Гоблин (реж. версия)» с id=80): переключение
  в обе стороны, сохранение пары ID+название, позиция/пауза и повторное
  открытие проверены live на «Матрице» (`protocols/closure-live-duplicate-translator.txt`);
  отсутствие сохранённого варианта при другом с тем же ID, смена зеркала,
  отказ сайта переключить элемент и запоздалый ответ — инструментальными
  тестами (`protocols/closure-build-and-tests.txt`).
- T53 подтверждён live частично (Матрица, 42:10, откат 3 c, восстановление
  перевода/качества/субтитров); остальные комбинации — тестами и остаются
  частично подтверждёнными, как и в этапе 4.
