<div align="center">

# Расписание

**Расписание уроков: Android-приложение без Gradle, виджет iPhone и веб-админка**

![Java](https://img.shields.io/badge/Java-E76F00?logo=openjdk&logoColor=white)
![Android](https://img.shields.io/badge/Android-3DDC84?logo=android&logoColor=white)
![Python](https://img.shields.io/badge/Python%203.11+-3776AB?logo=python&logoColor=white)
![License: MIT](https://img.shields.io/badge/license-MIT-green)

</div>

## О проекте

Android-приложение с расписанием уроков для школьного класса, виджет для iPhone и веб-админка для обновления расписания.

- **Android** (`src/kz/ras/app`): расписание на день и неделю, темы оформления, Premium по коду, push-уведомления об изменениях через Firebase Cloud Messaging, отчёты о падениях.
- **Сборка без Gradle**: `build.sh` собирает APK напрямую через `javac`, `d8` и `aapt2`, перед сборкой прогоняет тесты расписания.
- **Админка** (`admin/`): Python-сервер за Caddy, вход по паролю (на сервере хранится только scrypt-отпечаток), правка расписания и рассылка push.
- **iPhone** (`iphone/`): виджет для Scriptable, берёт данные с того же сервера.
- **Приватность**: сервер не хранит имя, телефон, почту и местоположение (см. `assets/privacy.txt`).

## Сборка

```sh
export ANDROID_TOOLS=/path/to/android-tools   # android.jar, d8, aapt2, json.jar
./build.sh                                     # build/Raspisanie.apk
```

Для публикации нужны свои ключи: подпись APK, `premium.key` и сервисный аккаунт Firebase. В репозиторий они не входят.
Адрес сервера задаётся переменными `RAS_SERVER` и `RAS_DOMAIN`.

---

<p align="center">Автор: <b>severom</b> · нужен похожий бот? Пишите в Telegram <a href="https://t.me/cunemu"><b>@cunemu</b></a></p>
