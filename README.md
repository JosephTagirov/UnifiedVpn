<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/hero-dark.svg">
  <img src="docs/assets/hero.svg" width="100%" alt="UnifiedVPN для Android и Windows">
</picture>

<p align="center">
  <strong>Подключение по подписке, раздельное туннелирование и защищённый DNS</strong>
</p>

<p align="center">
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-universal.apk"><img src="docs/assets/download-android.svg" width="324" alt="Скачать для Android 6+ · Universal APK"></a>
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-installer.exe"><img src="docs/assets/download-windows.svg" width="324" alt="Скачать для Windows x64 · установщик EXE"></a>
</p>

<p align="center">
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-arm64-v8a.apk"><strong>Android ARM64 · 69 МиБ</strong></a> &nbsp; · &nbsp;
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-portable.zip"><strong>Windows Portable · 187 МиБ</strong></a>
</p>

<p align="center">
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/latest">Stable 0.2.16</a> · Сборка 2026122102 ·
  <a href="https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/SHA256SUMS.txt">SHA-256</a> ·
  <a href="https://t.me/meesharr">Поддержка</a> ·
  <a href="#english">English</a>
</p>

<details>
<summary><strong>Какой файл выбрать?</strong></summary>

**Android 6 и новее.** Для современных телефонов с архитектурой arm64-v8a подойдёт [ARM64 APK](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-arm64-v8a.apk). Если архитектура неизвестна, скачайте [Universal APK · 203 МиБ](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-universal.apk). Он поддерживает arm64-v8a, armeabi-v7a и x86_64.

**Windows x64.** Для установки и обновления используйте [установщик EXE · 189 МиБ](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-installer.exe). Для запуска без установки распакуйте [Portable ZIP](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-portable.zip) и откройте `UnifiedVPN.exe`. Установщик без подписи Authenticode. Перед запуском сверьте контрольную сумму файла.

</details>

## Первое подключение

1. **Установите приложение.** Если у вас есть персональное приглашение, после установки вернитесь на его страницу.
2. **Добавьте доступ.** Нажмите кнопку импорта в приглашении и подтвердите добавление профилей. Ссылку на подписку можно вставить вручную в приложении.
3. **Подключитесь.** На Android выберите «Обычный VPN», на Windows выберите профиль. Нажмите «Подключить» и подтвердите системный запрос, если он появится.

Для подключения нужна действующая подписка или конфигурация сервера. Не публикуйте персональные ссылки, QR-коды и ключи в Issues.

## Возможности приложения

### Android

- **Обычный VPN** подбирает подключение автоматически. Можно выбрать протокол вручную. Доступны VLESS, Hysteria 2 и совместимые профили AmneziaWG, если они есть в подписке.
- **Обход белых списков** («Обход БС») использует отдельный набор профилей. При наличии подходящего профиля приоритет у МТС Линк. Выбор в одном режиме сохраняется независимо от другого.
- **Шторка** показывает активный режим. Через плитку быстрого доступа можно сменить режим, не открывая список конфигураций.
- **Раздельное туннелирование** позволяет включить VPN для всех приложений, выбрать отдельные приложения или указать исключения. Списки настраиваются отдельно для двух режимов.
- На главном экране видны время подключения и расход трафика за сеанс и за месяц.

### Windows

- Выберите «Авто», TUN, системный прокси или локальный SOCKS5. В режиме SOCKS5 укажите прокси в программе, которая должна его использовать.
- Поддерживаются VLESS, VMess, Hysteria 2 и совместимые конфигурации AmneziaWG. Для olcRTC и OpenFlux используйте режим прокси.
- На главном экране видно время текущего подключения. Сборка проверена на Windows 11 x64.

### DNS и обновления

**Защищённый DNS.** В версии 0.2.16 по умолчанию выбран режим «Авто» с резервным сервером. В настройках подключения можно выбрать Cloudflare, Google, Quad9 или прежние правила профиля. Изменения вступят в силу при следующем подключении. Для прямых исключений и программ со своим DNS могут действовать отдельные правила. Вне VPN сохраняются системные настройки DNS.

**Обновление приложения.** По умолчанию при запуске клиент проверяет канал Stable, если с прошлой проверки прошли сутки. Для проверки сразу откройте «Настройки» → «Обновление приложения». Клиент сравнивает версии на сайте и GitHub и предлагает совместимый файл. Установку нужно подтвердить.

- На Android клиент выбирает ARM64 для основной архитектуры arm64-v8a, иначе Universal. Устанавливайте APK поверх текущей версии.
- На Windows клиент предлагает EXE. Чтобы сохранить переносную версию, скачайте ZIP вручную.

**Обновление профилей** выполняется отдельно. Чтобы получить изменения подписки, обновите её в приложении. Переустанавливать клиент не требуется.

## English

[Android ARM64](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-arm64-v8a.apk) · [Android Universal](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-android-universal.apk) · [Windows setup](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-installer.exe) · [Windows portable](https://github.com/JosephTagirov/UnifiedVpn/releases/download/v0.2.16/UnifiedVPN-0.2.16-build.2026122102-windows-amd64-portable.zip)

Install UnifiedVPN, import your subscription or server profile, then connect. Choose Universal if you are unsure which Android APK to use. Windows users who prefer portable updates should download the ZIP manually. The Windows installer has no Authenticode signature.

## Документация и исходный код

Ветка `main` и архивы GitHub **Source code** содержат базовые исходники. В них нет всех изменений сборки 2026122102. Для установки используйте файлы по ссылкам вверху страницы.

[Сборка и справочник](docs/REFERENCE.md) · [Движки и протоколы](docs/ENGINES.md) · [Блокировка рекламы](docs/AD_BLOCKING.md) · [Сообщить об ошибке](https://github.com/JosephTagirov/UnifiedVpn/issues)

Проект основан на [olcbox](https://github.com/alananisimov/olcbox) Алана Анисимова. [Лицензия MIT](LICENSE) · [Правовая информация](docs/REFERENCE.md#юридическое-уведомление)
