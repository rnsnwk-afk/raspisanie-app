<p align="center">
  <picture>
    <source media="(max-width: 576px)" srcset="docs/readme/compact.svg">
    <img src="docs/readme/cover.svg" width="100%" alt="Расписание — Уроки и перемены">
  </picture>
</p>

<p align="center">
  <a href="#start"><img src="docs/readme/build-rose.svg" alt="Сборка" width="114"></a> &nbsp;
  <a href="https://github.com/rnsnwk-afk/raspisanie-app/archive/refs/heads/main.zip"><img src="docs/readme/zip.svg" alt="Скачать ZIP" width="147"></a>
</p>

<p align="center"><strong>Расписание уроков: Android-приложение без Gradle, виджет iPhone и веб-админка</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-E76F00?logo=openjdk&logoColor=white" alt="Java">
  <img src="https://img.shields.io/badge/Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white" alt="Python">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-View_and_Reference-lightgrey" alt="View and Reference License"></a>
</p>

## <a><img src="docs/readme/calendar.svg" width="35" alt="" align="absmiddle"></a>О проекте

Android-приложение с расписанием уроков для школьного класса, виджет для iPhone и веб-админка для обновления расписания.

- **Android** (`src/kz/ras/app`): расписание на день и неделю, темы оформления, Premium по коду, push-уведомления об изменениях через Firebase Cloud Messaging, отчёты о падениях.
- **Сборка без Gradle**: `build.sh` собирает APK напрямую через `javac`, `d8` и `aapt2`, перед сборкой прогоняет тесты расписания.
- **Админка** (`admin/`): Python-сервер за Caddy, вход по паролю (на сервере хранится только scrypt-отпечаток), правка расписания и рассылка push.
- **iPhone** (`iphone/`): виджет для Scriptable, берёт данные с того же сервера.
- **Приватность**: сервер не хранит имя, телефон, почту и местоположение (см. `assets/privacy.txt`).

<a id="start"></a>

## <a><img src="docs/readme/terminal.svg" width="35" alt="" align="absmiddle"></a>Сборка

```sh
export ANDROID_TOOLS=/path/to/android-tools   # android.jar, d8, aapt2, json.jar
./build.sh                                     # build/Raspisanie.apk
```

Для публикации нужны свои ключи: подпись APK, `premium.key` и сервисный аккаунт Firebase. В репозиторий они не входят.
Адрес сервера задаётся переменными `RAS_SERVER` и `RAS_DOMAIN`.

---

<p align="center">
  <a href="https://t.me/cunemu"><img src="docs/readme/dm-rose.svg" alt="Написать в Telegram" width="222"></a>
</p>

[Портфолио severom](https://github.com/rnsnwk-afk) · [Лицензия](LICENSE)
