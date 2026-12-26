# Конвертер м4а в мп3 — Android

Нативный Android-конвертер на Kotlin и Jetpack Compose с выразительным интерфейсом Material 3: мягкое свечение при касании, пружинная анимация и тактильный отклик.

## Возможности
- Множественный выбор M4A через системный выбор файлов.
- Сканирование выбранной папки, включая вложенные каталоги.
- Неограниченная локальная очередь, восстановление после перезапуска.
- MP3 320 / 256 / 192 / 128 кбит/с.
- Сохранение в выбранную папку или в Documents приложения.
- Автоматическое переименование при совпадении имён.
- Фоновая конвертация через WorkManager с уведомлением.
- Сохранение очереди, статусов, битрейта и папки результата.
- FFmpeg с AAC/M4A decoder и libmp3lame encoder.
- Исходные файлы не изменяются; аудио не отправляется на сервер.

## Требования
Android 7.0 (API 24) и новее. Пакет FFmpegKit Maintained audio 8.1.9 публикует ABI arm64-v8a и x86_64; старые 32-битные устройства не поддерживаются этой сборкой.

## Движок и лицензия
Используется dev.ffmpegkit-maintained:ffmpeg-kit-audio:8.1.9 (LGPL-3.0), поддерживаемая Android-ветка FFmpegKit с LAME/MP3 и аудиокодеками.
- https://github.com/ffmpegkit-maintained/ffmpeg
- https://github.com/ffmpegkit-maintained/ffmpeg/blob/main/docs/CORRESPONDING-SOURCE.md

## Сборка
Проект находится в каталоге m4a-to-mp3-android. Используются JDK 17, Gradle 8.13, Android Gradle Plugin 8.13.2 и Kotlin 2.2.21.
Команда: gradle :app:assembleRelease -p m4a-to-mp3-android
APK: app/build/outputs/apk/release/app-release.apk.
