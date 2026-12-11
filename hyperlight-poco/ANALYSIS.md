# Первичный анализ совместимости

Дата проверки: 2026-12-11. Анализ выполнен по двум APK, переданным в этом чате.

## Подтверждённые данные

| Параметр | HyperLight | POCO Launcher |
|---|---|---|
| Package name | `com.kiminonawa.HyperLight` | `com.mi.android.globallauncher` |
| Версия | `1.2.4(API-102)-LiquidGlass` | `RELEASE-8.01.03.330-261102-11251009-R` |
| versionCode | `124` | `801030330` |
| minSdkVersion | `36` | `35` |
| targetSdkVersion | `37` | `36` |

HyperLight использует LSPosed / libxposed metadata:

- `META-INF/xposed/module.prop`: `minApiVersion=102`, `targetApiVersion=102`, `staticScope=true`.
- `META-INF/xposed/scope.list` содержит `com.miui.home`, но **не** содержит `com.mi.android.globallauncher`.
- В DEX присутствуют launcher-related хуки, в том числе `SubScreenLauncherHook`, а также desktop blur / dock / widget-stack хуки.

В POCO Launcher 8.01.03.330:

- В AndroidManifest package name — `com.mi.android.globallauncher`.
- APK не содержит `classes.dex`; основная логика поставляется в нативных arm64-библиотеках (`libapp.so`, `libapp_launcher.so`, `libnative_widget_sdk.so`, `libresources_frb.so`).
- В строках `libapp.so` присутствуют внутренние идентификаторы `com.miui.home` (например, `com.miui.home:id/screen_content` и `com.miui.home.action.LAUNCHER_SLIDEUP_SETTING`). Это подтверждает сохранение части внутренних имён/ресурсов, но **не доказывает**, что Java-классы, ожидаемые хуками HyperLight, доступны в процессе POCO Launcher.

## Сверка с документацией разработчика HyperLight

В опубликованной документации разработчика указано, что launcher-функции — это native hooks для Rust launcher в scope `com.miui.home`; для них нужны LSPosed не ниже 2.20-7854 и Zygisk Next не ниже 1.50. Разработчик сообщает о проверенных версиях лаунчера в диапазоне `7751 ~ 0311` и предупреждает, что за его пределами некоторые функции могут работать с ошибками.

Твой versionName `8.01.03.330` не совпадает с форматом границ `7751 ~ 0311`, поэтому без точного сопоставления upstream-версий нельзя подтвердить, что эта сборка попадает в проверенный диапазон. Также пока неизвестны версии LSPosed и Zygisk Next на устройстве.

## Вывод

Подтверждённая причина, по которой HyperLight не будет автоматически применяться к этому APK через текущую статическую область LSPosed: несовпадение имени пакета в scope. Установленный POCO Launcher имеет пакет `com.mi.android.globallauncher`, тогда как в scope указан `com.miui.home`.

Добавление `com.mi.android.globallauncher` в `scope.list` — необходимый первый эксперимент, но **не является доказанным исправлением**. Из-за Flutter/Rust/native-архитектуры лаунчера и возможного отличия версии от проверенного диапазона часть native hooks может не совпасть с этой сборкой. Нельзя обещать работу Liquid Glass только после изменения scope.

## Следующие проверки перед выпуском APK

1. Уточнить версии LSPosed и Zygisk Next на устройстве.
2. Проверить реальные загружаемые классы / native hooks POCO Launcher на устройстве через LSPosed verbose logs и logcat.
3. Добавить пакет POCO в scope отдельной тестовой сборки, не удаляя исходные цели.
4. Проверить запуск лаунчера, отсутствие bootloop/crash и фактическую работу каждого поддерживаемого эффекта.
5. Подписать тестовый APK и проверить установку. Переподписанный APK может потребовать удаления исходной установки HyperLight перед установкой.

## Идентификация исследованных файлов

- HyperLight SHA-256: `89445a5909e94962343bb70df6197f517cf27daab945c820741e4ea260b9d69a`
- POCO Launcher SHA-256: `1463d2d987914ff776b818e843477ebeabba7ac72c31746da12249e9e4b6bcd3`

Оригинальные APK в этот репозиторий не добавлялись.
