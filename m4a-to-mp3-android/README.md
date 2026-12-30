# Конвертер медиа — Android

Нативный Android-конвертер на Kotlin и Jetpack Compose с выразительным интерфейсом Material 3: мягкое свечение при касании, пружинная анимация и тактильный отклик.

## Возможности
- Множественный выбор M4A через системный выбор файлов.
- Сканирование выбранной папки, включая вложенные каталоги.
- Неограниченная локальная очередь, восстановление после перезапуска.
- MP3 320 / 256 / 192 / 128 кбит/с и автоматический подбор битрейта по исходному аудиопотоку.
- По умолчанию сохраняет файлы в общую память телефона: Download/Конвертер м4а в мп3.
- На Android 10+ использует MediaStore; на Android 7–9 создаёт такую же папку в общей Download с разрешением на запись.
- Можно выбрать альтернативную папку через системный Android-пикер.
- Автоматическое переименование при совпадении имён.
- Фоновая пакетная конвертация через WorkManager с уведомлением.
- Параллельная обработка: не более 75% доступных приложению логических CPU-ядер, по одному FFmpeg-потоку на файл.
- Полоса прогресса в реальном времени на основе статистики FFmpeg, обработанное количество, примерное оставшееся время и число активных задач.
- Сохранение очереди, статусов, выбранного режима качества и папки результата.
- FFmpeg с AAC/M4A decoder и libmp3lame encoder.
- Исходные файлы не изменяются; аудио не отправляется на сервер.

## Ограничение CPU
Приложение не может зафиксировать ровно 75% загрузки CPU: фактическая загрузка зависит от частоты процессора, кодека, охлаждения, температуры и системного планировщика Android. Вместо искусственного CPU throttle приложение ограничивает количество одновременных конвертаций до 75% доступных логических ядер. Например, на восьми доступных ядрах одновременно запускается до шести независимых задач. Android может дополнительно снижать частоты при нагреве.

## Требования
Android 7.0 (API 24) и новее. Пакет FFmpegKit Maintained audio 8.1.9 публикует ABI arm64-v8a и x86_64; старые 32-битные устройства не поддерживаются этой сборкой.

## Движок и лицензия
Используется dev.ffmpegkit-maintained:ffmpeg-kit-audio:8.1.9 (LGPL-3.0), поддерживаемая Android-ветка FFmpegKit с LAME/MP3 и аудиокодеками.
- https://github.com/ffmpegkit-maintained/ffmpeg
- https://github.com/ffmpegkit-maintained/ffmpeg/blob/main/docs/CORRESPONDING-SOURCE.md

## Сборка
Проект находится в каталоге m4a-to-mp3-android. Используются JDK 17, Gradle 9.6.0 и Android Gradle Plugin 9.4.0 и Compose Compiler plugin 2.5.0 (AGP 9 использует встроенную поддержку Kotlin).
Команда: gradle :app:assembleDebug -p m4a-to-mp3-android.


## Android 1.1.0
- Material 3 Expressive 1.5.0 and expressive motion/theme.
- Official LinearWavyProgressIndicator for conversion and update download progress.
- In-app GitHub release checker, APK download, and Android package installer handoff.
- The updater uses HTTPS GitHub releases and only considers tags with the `android-v` prefix.


## Android 1.3.0
- MP3 quality selection moved from Settings to an interactive card on the home screen.
- Animated Material 3 Expressive quality picker expands from the center with a moving blur transition over the screen.
- Automatic mode probes each M4A audio stream and selects a practical 128/192/256/320 kbps MP3 preset; lossless sources use 320 kbps and missing bitrate metadata falls back to 192 kbps.
- Added unit tests for automatic bitrate mapping and lossless/unknown-source handling.

## Android 1.2.0
- Direct output to the phone's Download folder or internal-storage root with Android's All files access special permission on Android 11+.
- Other folders continue to use the Storage Access Framework.
- File-manager "Open with" / share targets for M4A types only, labeled "Перевести в MP3"; the activity validates the extension and MIME type before queueing.
- Incoming M4A files are copied into app-private storage before a background worker starts, so temporary external URI grants do not expire mid-conversion.
- Update card icon sizing and padding corrected.
- Unit tests cover M4A extension/MIME filtering and filesystem output-target encoding.

Android restricts the system document-tree picker from granting the internal-storage root and Download on Android 11+, so the app requests MANAGE_EXTERNAL_STORAGE only when the user explicitly selects one of those two direct-save destinations. This is a special settings grant, not a normal runtime permission. The user can deny it and keep using the normal folder picker.


## Android 1.5.0 — навигация и Liquid Glass
- Верхний анимированный переключатель объединяет режимы M4A, MP4 → MP3 и VK → AVI.
- Нижняя плавающая панель разделена на три основных раздела: «Конвертер», «Очередь» и «Настройки».
- Выбранная вкладка подсвечивается движущейся стеклянной капсулой с пружинной анимацией; переходы между инструментами и разделами сопровождаются плавным боковым сдвигом и затуханием.
- В настройки добавлены режимы Acrylic Glass и Liquid Glass, а также регулировки размытия, непрозрачности, бликов и линзового преломления.
- Параметры внешнего вида применяются в реальном времени и сохраняются между запусками приложения.
- Сохранены исходный applicationId и постоянный ключ подписи OTA; versionCode повышен до 8 для установки поверх версии 1.4.0.

## Android 1.4.0 — объединение медиа-инструментов
- Добавлена вкладка VK: загрузка доступных видео из VK и VK Live с обработкой ссылок вида `vkvideo.ru/live-OWNER_ID_VIDEO_ID`.
- Ссылки VK Live нормализуются в адрес соответствующей страницы видео перед передачей встроенному загрузчику.
- Видеофайлы загружаются в `Download/VK Видео` в AVI с перекодированием видео в MPEG-4 Part 2 с высоким качеством (FFmpeg q:v 2) и аудио в MP3 320 кбит/с; это реальное перекодирование, а не переименование расширения. На Android 10+ AVI публикуется через MediaStore; на Android 7–9 сохраняется в общей Download/VK Видео после стандартного разрешения на запись.
- Добавлена отдельная вкладка MP4 → MP3: извлекается первая доступная аудиодорожка; исходное видео не изменяется.
- M4A → MP3 остаётся доступным в прежней вкладке, а MP4 и M4A используют общую очередь и прежний каталог результатов.
- Нижняя панель обновлена до плавающего Liquid Glass на базе AndroidLiquidGlass / Backdrop от Kyant.
- Встроенное OTA-скачивание показывает процент, текущую скорость в B/s, KB/s или MB/s и число загруженных байтов.
- Сохранены `applicationId=ru.pirtech.m4atomp3`, versionCode обновляется отдельно, а релизная подпись должна совпадать с ранее сохранённым ключом GitHub Actions cache.
- VK-загрузка рассчитана на видео, доступные аккаунту без обхода ограничений доступа; вход в VK и обход приватности не выполняются.
