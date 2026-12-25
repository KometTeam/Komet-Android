# Komet для Android

Неофициальный клиент мессенджера MAX для Android на Kotlin и Jetpack Compose. Это нативная версия [Komet](https://github.com/KometTeam/Komet) от той же команды. С сервером приложение общается через [kolibri-sdk](https://github.com/KometTeam/kolibri-sdk).

Проект не связан с MAX или VK. Используйте его на свой риск: сервер может сбросить сессию или заблокировать аккаунт.

## Установка

APK лежат в [релизах](https://github.com/KometTeam/Komet-Android/releases/latest). Обычно нужен `arm64-v8a`; `universal` подойдёт любому устройству, но весит в несколько раз больше. Нужен Android 6.0 или новее. Обновления приложение предлагает само.

Новости — в [Telegram-канале](https://t.me/TeamKomet).

## Что умеет

- Вход по SMS и звонку, облачный пароль, подтверждение входа в веб-версию по QR.
- Чаты, папки, архив, поиск, черновики.
- Форматирование, ответы, правка, пересылка, реакции, отложенные сообщения, опросы, стикеры.
- Фото, видео, файлы, голосовые и кружочки, редактор фото и видео перед отправкой.
- Голосовые звонки один на один.
- Группы и каналы: участники, администраторы, права, ссылки-приглашения.
- Истории, боты и мини-приложения.
- Код-пароль, шифрование переписки паролем (совместимо с Komet на Flutter), зашифрованная база.
- Работа в фоне без Google Play Services, прокси SOCKS5 и HTTP.

Пока нет видеозвонков и групповых звонков.

## Сборка

Нужны JDK 21, Android SDK с NDK `27.0.12077973` и Rust 1.88+ через rustup.

```sh
git clone --recursive https://github.com/KometTeam/Komet-Android.git
cd Komet-Android
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
tool/build_kolibri_sdk.sh
./gradlew :app:assembleDebug
```

`tool/build_kolibri_sdk.sh` собирает kolibri-sdk из субмодуля. Запускайте его заново после обновления субмодуля. В первый раз он скачивает около 450 МБ libwebrtc для звонков в `~/.cache/komet-webrtc`.

Тесты: `./gradlew :app:testDebugUnitTest`.

## Хотите помочь?

Нашли ошибку и сами её исправили? Присылайте pull request.

## Лицензия

[GPL-3.0-or-later](COPYING).
