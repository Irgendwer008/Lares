<p align="center">
  <img src="docs/Logo_long.svg" alt="Lares" width="280">
</p>

<p align="center"><b>Blocks distracting apps and websites – loosening needs a guardian code.</b></p>

Lares is a free and open-source Android app that helps you use social media less. You choose the
apps and websites to block – always, after a daily time limit, or by a weekly schedule. Changing
the rules needs a code that only a trusted person – your **guardian**, e.g. a friend or family
member – knows.

> **Status:** version 1.3.0 – available on Google Play.

Disclaimer: This app would not have been possible without the use of AI. While everything
generated was checked over, there may still be bugs hidden in the code. If you find any, feel free
to open an issue [here](https://github.com/Irgendwer008/Lares/issues), if there isn't already one
for your bug!

## Features
- **Privacy first** – Lares only asks for the permissions your current settings need. It doesn't
  connect to the internet at all, except to send guardian notifications if you set them up.
- **App and website blocking** – always blocked, with a daily time limit or by a schedule, with a
  full block screen. Website blocking reads the address bar of supported browsers (Chrome, Firefox, Brave,
  Edge, Samsung Internet, DuckDuckGo, …); other browsers are blocked while it's on. No VPN, so your
  own VPN keeps working.
- **Schedules** – weekly time tables with windows per weekday: blocked, with a timer or free (e.g.
  blocked during school hours, 30 minutes in the evening, free on Saturday afternoon). Edited in a
  calendar-like week view and usable by any rule or group.
- **Groups** – several apps and websites can share one limit (e.g. YouTube app + youtube.com +
  alternative clients). **Templates** for popular social apps, including alternative clients.
- **Guardian code** – a password or an authenticator app (TOTP) set up by the guardian, plus a
  one-time recovery code. By default every change to the rules needs it (optionally only
  loosening). A correct code unlocks for 10 minutes; pauses can be started from there.
- **Tamper protection** – prevent uninstalling (device administrator), guard Lares' own system
  settings pages, and notify the guardian about tampering (Telegram, ntfy, email, Matrix or a
  webhook): permissions turned off, protection gaps, clock changes, repeated wrong codes.
- **Countdown and warnings** before something gets blocked; usage bars and schedule states on the
  main screen.
- **Usage stats** (optional, stays on the phone) – the last 7 days on the main screen as a chart:
  share of the allowed time used, split into the apps and groups behind it, and how often
  something was blocked; a stats page for 30 days or everything. The guardian can hide rules as
  "private" and get a weekly summary (totals only).
- **Home screen widgets** – time left, today, and the last 7 days.
- **Export, share and import** rules – also with the browser extension.
- **Two blocking modes** – Accessibility service (recommended) or usage access + overlay.
- English, German and French; Lares colors or your wallpaper colors (Material You); phones and
  tablets (two-pane layouts in landscape).

## Changelog
What changed in each version: [docs/changelog.md](docs/changelog.md).

## Browser extension
For computers there is also **Lares Browser Edition**, a browser extension that blocks websites in
desktop browsers: **[Firefox add-on](https://addons.mozilla.org/firefox/addon/lares/)** ·
[source code](https://github.com/Irgendwer008/Lares-BrowserEdition). It is a separate project with
its own setup and may lag a little behind the newest app version.

## Privacy
Lares works entirely on your phone: no account, no analytics, no tracking, no ads. It only asks for
the permissions your current settings need, and it connects to the internet only to send guardian
notifications – **if** you set them up in the settings. For details, see the
[privacy policy](https://irgendwer008.github.io/Lares/privacy-policy.html).

## Permissions
| Permission | Why |
|---|---|
| Accessibility service (one of the two modes) | Detect the app in the foreground, read the address bar of supported browsers (website blocking), recognize Lares' own settings pages (settings guard). Nothing else of the screen is read; nothing is stored or sent. |
| Usage access + display over other apps (the other mode) | Alternative blocking mode without the Accessibility service. |
| Device administrator (optional) | Only to prevent uninstalling Lares; no other admin rights are used. |
| Notifications (optional) | Only if limit warnings are switched on. |
| Internet | Only used for guardian notifications, if you set up a channel. |
| Run at startup | Restart protection after a reboot or update. |

## Building
Requirements: JDK 17 or newer and the Android SDK (compile SDK 37).

```sh
./gradlew assembleDebug           # debug build
./gradlew testDebugUnitTest       # unit tests
./gradlew lintDebug               # lint (missing translations are errors)
./gradlew assembleLocalRelease    # optimized, debug-signed – for testing on a device
./gradlew assembleRelease         # release (unsigned unless keystore.properties exists)
```

Release signing and versioning are described in [Distribution](docs/distribution.md).

## Documentation
The project wiki lives in [`docs/`](docs/README.md): requirements, architecture, blocking,
unlock & security, notifications, localization, distribution and design decisions.

## Contributing
Contributions are welcome – see [CONTRIBUTING.md](CONTRIBUTING.md).

## License
Lares is free software, licensed under the [GNU General Public License v3.0 or later](LICENSE).
Third-party libraries and their licenses are listed in the app (Settings → Open-source libraries).
