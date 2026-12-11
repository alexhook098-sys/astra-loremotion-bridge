# LIRA RIFE Android prototype

Отдельное Android-приложение-контроллер для уже проверенного генератора в Termux. ASTRA не изменяется.

## Что делает MVP

- Выбор START и END через системный выбор изображений.
- Копирование входов в Download/LiraRife/input.
- Запуск существующих `generate.sh` и `make_video.sh` через Termux RUN_COMMAND.
- Настройки первой версии фиксированы: balanced, 20 промежуточных кадров, 24 FPS.
- Результат: Download/LiraRife/lira_output.mp4.

## Важное ограничение первой версии

Это пока не автономный движок внутри APK. Приложение использует установленный Termux, RIFE v4.6 Vulkan binary и модель на устройстве. Это позволяет не перепаковывать неподтверждённые бинарники и веса в APK. Следующий этап — проверить запуск с реального Android, затем решить, можно ли безопасно перенести runtime внутрь приложения.

## Требования на телефоне

1. Установить Termux.
2. В Termux выполнить `termux-setup-storage`.
3. Убедиться, что каталог `~/lira-rife-generator` содержит актуальные `generate.sh` и `make_video.sh`.
4. Убедиться, что RIFE binary и модель лежат по путям:
   - `~/rife-v4.6-adreno-no-precision/rife-v4.6/rife-ncnn-vulkan`
   - `~/rife-v4.6-adreno-no-precision/rife-v4.6/model`
5. Разрешить внешние команды Termux: в `$PREFIX/etc/termux/termux.properties` установить `allow-external-apps = true`, затем перезапустить Termux.

## Сборка APK

GitHub Actions workflow `.github/workflows/lira-rife-android.yml` собирает debug APK при изменениях в этой папке. APK появится в артефактах workflow под именем `lira-rife-debug-apk`.

## Следующие проверки

- Проверить разрешение на доступ к Download на Android 10 и Android 13.
- Проверить, что Termux принимает RUN_COMMAND от приложения.
- Проверить полный запуск и появление MP4.
- Добавить наблюдение за статусом/ошибками, выбор числа кадров и FPS.
- После подтверждения стабильности исследовать автономный запуск Vulkan runtime без Termux.
