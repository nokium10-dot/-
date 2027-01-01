# PirPrint Pro — постоянная подпись

Для релизных APK используется отдельный PKCS#12 keystore. Не коммитьте `release-key.p12` в репозиторий.

## Один раз добавить GitHub Actions Secrets

Откройте: https://github.com/nokium10-dot/-/settings/secrets/actions

Создайте четыре **Repository secrets**:

- `PIRPRINT_KEYSTORE_BASE64` — всё содержимое файла `PIRPRINT_KEYSTORE_BASE64.txt`.
- `PIRPRINT_STORE_PASSWORD` — значение из файла `SECRETS.txt`.
- `PIRPRINT_KEY_PASSWORD` — значение из файла `SECRETS.txt`.
- `PIRPRINT_KEY_ALIAS` — значение из файла `SECRETS.txt`.

Значения паролей нельзя класть в исходный код, коммиты, Issues или Release assets. Храните резервную копию файла keystore и паролей отдельно: без них нельзя подписывать обновления тем же сертификатом.

## Создать релиз

После добавления секретов откройте Actions → Release PirPrint Pro → Run workflow, укажите версию и запустите. Workflow декодирует keystore только во временной среде GitHub Actions, собирает release APK, проверяет подпись и публикует GitHub Release.

Обычный Build workflow продолжит собирать debug APK, пока все четыре секрета не заданы; после их добавления он будет собирать постоянную release-подпись.
