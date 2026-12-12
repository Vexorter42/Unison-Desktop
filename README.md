<div align="center">

<img src="docs/logo.png" width="112" alt="Unison logo" />

# Unison для Windows и Mac

**Яндекс Музыка, YouTube, SoundCloud и ВКонтакте — в одном плеере на компьютере.**<br/>
Моя волна, единый поиск, перенос плейлистов, синхронные тексты и Liquid Glass.

[![Release](https://img.shields.io/github/v/release/Vexorter42/Unison-Desktop?style=flat-square&label=release&labelColor=0d0d10&color=7a4dff)](https://github.com/Vexorter42/Unison-Desktop/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Vexorter42/Unison-Desktop/total?style=flat-square&labelColor=0d0d10&color=4d71ff)](https://github.com/Vexorter42/Unison-Desktop/releases)
[![Поддержать Unison на DonationAlerts](https://img.shields.io/badge/DonationAlerts-Поддержать%20Unison-F57D07?style=flat-square&logo=heart&logoColor=white)](https://www.donationalerts.com/r/nick556655)
[![Поддержать Unison на CloudTips](https://img.shields.io/badge/CloudTips-Поддержать%20Unison-4788F4?style=flat-square&logo=heart&logoColor=white)](https://pay.cloudtips.ru/p/87298c71)
![Windows](https://img.shields.io/badge/Windows-10%20%7C%2011-0078d4?style=flat-square&labelColor=0d0d10&logo=windows&logoColor=white)
![macOS](https://img.shields.io/badge/macOS-Apple%20Silicon-555555?style=flat-square&labelColor=0d0d10&logo=apple&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7f52ff?style=flat-square&labelColor=0d0d10&logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Compose%20Multiplatform-1.12-4285f4?style=flat-square&labelColor=0d0d10&logo=jetpackcompose&logoColor=white)
[![License](https://img.shields.io/badge/license-GPL--3.0-2ec4b6?style=flat-square&labelColor=0d0d10)](LICENSE)

[**Скачать для Windows и Mac**](https://github.com/Vexorter42/Unison-Desktop/releases/latest) · [Возможности](#возможности) · [Liquid Glass](#liquid-glass) · [Установка](#установка) · [Обновления](#обновления) · [Сборка](#сборка-из-исходников) · [Unison для Android](https://github.com/Vexorter42/Unison)

<br/>

<table>
  <tr>
    <td><img src="docs/screenshots/home.png" width="280" alt="Главная" /></td>
    <td><img src="docs/screenshots/search.png" width="280" alt="Поиск" /></td>
    <td><img src="docs/screenshots/settings.png" width="280" alt="Настройки" /></td>
  </tr>
  <tr align="center">
    <td><sub><b>Моя волна</b></sub></td>
    <td><sub><b>Единый поиск</b></sub></td>
    <td><sub><b>Liquid Glass</b></sub></td>
  </tr>
</table>

</div>

---

## Возможности

| | |
|---|---|
| **Моя волна** | На весь экран, как на телефоне: живой фон в цветах настроения, настроения и характер. Лайки и пропуски уходят в Яндекс и учат волну |
| **Микс в волне** | По желанию подмешивает похожие треки с YouTube в Мою волну |
| **Единый поиск** | Ищет треки и авторов в разных сервисах; близкие совпадения поднимаются выше. Можно выбрать одного из исполнителей и искать его отдельно |
| **Умная замена** | Нет подписки, трек удалён или YouTube просит «подтвердить, что вы не бот» — играет копия из другого сервиса |
| **SoundCloud** | Ремиксы, демо и независимые авторы — без входа. Треки только для подписки Go+ пропускаются |
| **Радио по треку** | Бесконечное «похожее» от любой песни из любого сервиса |
| **Медиатека** | «Мне нравится» и плейлисты Яндекса и YouTube Music, «Любимое Unison» — свой плейлист лайков |
| **Перенос** | Перед созданием плейлиста можно проверить совпадения, выбрать трек вручную или пропустить его |
| **Аккаунт Unison** | Закрытая синхронизация библиотеки с личным сервером; доступ выдаёт владелец |
| **Мои плейлисты** | Треки из любых сервисов в одном плейлисте |
| **Тексты** | Синхронные тексты песен (LRCLIB) с автопрокруткой, клик по строке — перемотка |
| **Плеер** | Управляемая очередь, восстановление позиции после запуска, кроссфейд, медиаклавиши и кнопка «Поделиться» |
| **Офлайн** | Скачивание доступных плейлистов с учётом общих треков и их размера. SoundCloud и HLS-потоки воспроизводятся онлайн |
| **Синхронизация** | Закрытый аккаунт для друзей: время и результат синхронизации, запуск при открытии по желанию |
| **Эквалайзер** | 10 полос с настройкой в реальном времени, пресеты, предусиление и защита от перегрузки; доступен из нижнего плеера |
| **История** | Полный список прослушиваний с датами и повторами; подгрузка следующей сотни записей без общего лимита |
| **Вход в сервисы** | Яндекс и YouTube Music — через браузер; альтернативный вход ВК — в приложении |
| **Оформление** | Liquid Glass или классическое тёмное стекло, 11 палитр или цвета из обложки текущего трека |
| **Резервная копия** | Свои плейлисты, «Любимое», статистика и настройки — в один файл того же формата, что на телефоне: переносится в обе стороны |
| **Обновления** | Приложение само находит новую версию на GitHub и ставит её поверх |

### Liquid Glass

Тема в духе iOS 26, как в Android-версии — включается в Настройки → Оформление:

- **настоящее стекло** у боковой панели, плеера и панелей текста и очереди: размывает фон и преломляет его у краёв, с лёгкой хроматической аберрацией (свой шейдер на Skia);
- **пузырь-индикатор** перетекает между вкладками на пружине: в полёте вытягивается, на месте «оседает»;
- **переключатели-капли**: бегунок тянется на ходу, а при нажатии раздувается и становится прозрачной линзой;
- **живой фон** из медленно плавающих цветных пятен, **11 палитр** — или **цвета из обложки** текущего трека.

## Установка

### Windows

1. Скачайте `Unison-Desktop-x.y.z.msi` (или `.exe`) из [последнего релиза](https://github.com/Vexorter42/Unison-Desktop/releases/latest).
2. Запустите. Установщик не подписан, поэтому Windows может показать «Windows защитила ваш компьютер» — нажмите **«Подробнее» → «Выполнить в любом случае»**.
3. Настройки → войдите в Яндекс и, по желанию, во ВКонтакте и YouTube Music.

Права администратора не нужны: Unison ставится в профиль пользователя. VLC уже внутри — отдельно ставить ничего не надо.

### Mac с Apple Silicon

1. Скачайте `Unison-Desktop-…-macos-arm64.dmg` из [последнего релиза](https://github.com/Vexorter42/Unison-Desktop/releases/latest).
2. Откройте DMG и перенесите Unison в «Программы». Пакет пока не подписан Apple Developer ID: при первом запуске откройте приложение через **Control + клик → Открыть** или разрешите запуск в **Системные настройки → Конфиденциальность и безопасность**.
3. Запустите Unison. Библиотеки воспроизведения входят в DMG; отдельно устанавливать VLC не нужно.

Внутри Unison всё ещё используется libVLC. Это убирает зависимость от установленного приложения VLC, но сохраняет сам аудиодвижок.

Для входа через браузер нужен Chrome или Edge. Вход в YouTube Music на Mac завершите закрытием отдельного окна браузера после открытия YouTube Music; если автоматическое чтение cookie не сработало, воспользуйтесь ручным входом в настройках.

> **Яндекс Музыка:** полные треки — с подпиской Плюс. Без неё Яндекс отдаёт превью, и Unison играет трек с YouTube.
>
> **Вход:** кнопка «Войти через браузер» открывает отдельное окно Chrome или Edge с чистым профилем — без ваших вкладок и паролей. Вы входите сами; когда вход завершён, Unison забирает токен или cookie и закрывает окно, а временный профиль удаляет. Если окно не подходит — «Ввести вручную».
>
> **ВКонтакте:** доступен альтернативный неофициальный вход без Kate Mobile. Логин, пароль и код подтверждения вводятся в Unison и отправляются ВК; пароль не сохраняется. Токен нового входа защищён средствами Windows или Связкой ключей macOS. ВК может ограничивать доступ к аудио; HLS-потоки воспроизводятся онлайн и не скачиваются.

## Обновления

Unison проверяет [релизы этого репозитория](https://github.com/Vexorter42/Unison-Desktop/releases) при запуске и раз в 12 часов. Когда выходит новая версия, внизу боковой панели появляется **«Обновить»**. На Windows установщик скачивается и ставится поверх; на Mac открывается DMG, из которого нужно перенести новую версию в «Программы». Проверить вручную — Настройки → Обновления.

Настройки, вход в аккаунты и «Любимое» хранятся отдельно: в `%APPDATA%\Unison` на Windows и `~/.unison` на Mac.

## Архитектура

```mermaid
flowchart LR
    UI["Compose Desktop UI<br/>стекло · цвета обложки"] --> Engine["PlaybackEngine<br/>очередь · волна · медиаклавиши"]
    UI --> Search["SearchRepository<br/>склейка дублей"]
    Engine --> Resolver["StreamResolver<br/>ссылка в момент игры"]
    Resolver -->|"не играет?"| Fallback["замена из другого сервиса"]
    Engine --> Proxy["StreamProxy<br/>127.0.0.1 → OkHttp"] --> VLC["libVLC"]
    Search & Resolver --> Y["Яндекс Музыка"]
    Search & Resolver --> V["ВКонтакте"]
    Search & Resolver --> T["YouTube · SoundCloud<br/>NewPipe Extractor"]
```

VLC получает поток не напрямую, а через локальный прокси на OkHttp: так работают запасной DNS (DoH, если VPN ломает системный), нужный YouTube User-Agent и перемотка (Range).

<details>
<summary>Структура проекта</summary>

```
src/main/kotlin/com/musichub/
├── desktop/     запуск, окно, медиаклавиши (WinAPI), вход через окно браузера
├── yandex/      API Яндекс Музыки: поиск, лайки, плейлисты, Моя волна
├── vk/          API ВКонтакте (аудио)
├── youtube/     YouTube и YouTube Music через NewPipe Extractor
├── soundcloud/  SoundCloud через NewPipe Extractor
├── search/      объединённый поиск и сопоставление треков между сервисами
├── playback/    плеер на libVLC, локальный прокси потоков, замена источника
├── lyrics/      тексты (LRCLIB)
├── transfer/    перенос плейлистов между сервисами, разбор ссылок
├── update/      обновления через GitHub Releases
├── data/        настройки, «Любимое», свои плейлисты (JSON в %APPDATA%\Unison)
└── ui/          экраны, Liquid Glass, палитры, загрузка обложек
```

Сервисы (Яндекс, ВК, YouTube, поиск, тексты) общие с [Android-версией](https://github.com/Vexorter42/Unison).

</details>

## Сборка из исходников

Нужны JDK 21 и установленный [VLC](https://www.videolan.org/vlc/) 3.x на компьютере, где **собирается** приложение. В Windows и Mac установщики копируют из VLC libvlc и плагины; пользователю VLC устанавливать не требуется.

```bash
git clone https://github.com/Vexorter42/Unison-Desktop.git
cd Unison-Desktop
./gradlew run                       # запустить
./gradlew packageMsi packageExe     # установщики → build/compose/binaries/main/{msi,exe}
```

На Mac с Apple Silicon:

```bash
bash scripts/create-macos-icon.sh
./gradlew packageDmg              # → build/compose/binaries/main/dmg
```

Для локальной сборки Mac разместите VLC 3.x для Apple Silicon в `/Applications` или укажите каталог с папками `lib` и `plugins` через `-PmacVlcDir=...`.

Для альтернативного входа ВК задайте сборке параметр клиента через переменную окружения `UNISON_VK_TEST_CLIENT_SECRET`. Без неё этот способ входа недоступен; для пробной упаковки без него добавьте `-PallowMissingVkClient=true`. Параметр включается в приложение и может быть извлечён получателем сборки; не используйте в нём личные пароли или токены аккаунтов.

Сборка для Mac выполняется на Mac. Workflow `macOS Apple Silicon` в GitHub Actions собирает DMG на arm64 runner и по указанному тегу добавляет его к существующему релизу.

VLC не в `C:/Program Files/VideoLAN/VLC`? Укажите путь: `-PvlcDir=D:/VLC`.

### Проверки

```bash
./gradlew smokeCheck     # поиск, склейка, YouTube/Яндекс/SoundCloud, перемотка, медиаклавиша, текст, Моя волна
./gradlew uiCheck        # настоящий интерфейс без окна: поиск → клик → играет; скриншоты в build/ui-check
./gradlew loginCheck     # окно входа открывается, токен и cookie читаются, окно закрывается само
./gradlew updateCheck    # находит последний релиз и скачивает установщик (без установки)
./gradlew transferCheck  # разбор ссылок и перенос в «Мои плейлисты» (в сервисах ничего не создаётся)
./gradlew backupCheck    # резервная копия в формате телефона (на временной папке данных)
./gradlew startupCheck   # время запуска VLC из той же папки, что в установщике
./gradlew shotsCheck     # скриншоты экранов без звука; -Ppalette=0 — на временной копии настроек
```

### Выпуск обновления

Одна команда поднимает версию, собирает `.msi` и `.exe`, коммитит, ставит тег и публикует GitHub Release — установленные копии увидят его как обновление:

```bash
./scripts/release.sh 0.1.2 "Что нового в этой версии"
```

Номер версии должен расти: установщик Windows заменяет только более старую версию.

## Стек

[Kotlin](https://kotlinlang.org) · [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/) · [vlcj](https://github.com/caprica/vlcj) + [libVLC](https://www.videolan.org/vlc/libvlc.html) · [OkHttp](https://square.github.io/okhttp/) · [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) · [JNA](https://github.com/java-native-access/jna) · [LRCLIB](https://lrclib.net)

## Дисклеймер

Unison — неофициальный личный проект и не связан с Яндексом, VK, Google или SoundCloud. Он использует неофициальные API, поэтому после обновлений сервисов что-то может перестать работать. Музыку вы слушаете со своих аккаунтов и подписок; приложение не распространяет контент.

## Лицензия

[GPL-3.0](LICENSE) — так же, как у [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor), на котором работают YouTube и SoundCloud. В установщик входит [libVLC](https://www.videolan.org) (LGPL-2.1).
