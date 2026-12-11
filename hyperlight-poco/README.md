# HyperLight POCO Edition — адаптация

Цель: проверить и адаптировать HyperLight 1.2.4 (LiquidGlass) для POCO Launcher
8.01.03.330 на POCO X8 Pro с HyperOS 4.0.8.0.XPJEUXM.D02 (EU).

## Исходные файлы

Оригинальные APK переданы отдельно в чате:
- HyperLight 1.2.4: `HyperLight_1.2.4.API-102.-LiquidGlass.apk`
- POCO Launcher: `POCO Launcher RELEASE-8.01.03.330-261102-11251009-R.apk`

Оригинальные APK не добавляются в публичный репозиторий.

## Результаты анализа

См. [ANALYSIS.md](ANALYSIS.md). Главное обнаруженное несовпадение:

- HyperLight scope содержит `com.miui.home`.
- Твой POCO Launcher имеет package name `com.mi.android.globallauncher`.
- В POCO APK нет DEX; его основная логика находится в нативных Flutter/Rust-библиотеках.

Добавить POCO package в LSPosed scope — первый эксперимент, но не гарантия работы хуков. Скрипт `tools/add_poco_scope.py` создаёт только промежуточный APK с изменённым `scope.list`; он не подписывает APK и не исправляет несовместимые хуки.

## Текущее состояние

- [x] Создана отдельная ветка; `main` не изменяется.
- [x] Извлечены package name, versionCode, min/target SDK и LSPosed scope.
- [x] Найдено несовпадение package name / static scope.
- [x] Добавлен скрипт для подготовки scope-only тестовой сборки.
- [ ] Проверка реальных загружаемых классов и методов на устройстве.
- [ ] Исправление несовместимых хуков (если они обнаружатся).
- [ ] Подпись, установка и тестирование APK на POCO X8 Pro.

**Пока готового и проверенного APK нет.** Не устанавливай неподписанный промежуточный файл.
