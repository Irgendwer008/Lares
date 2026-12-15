# Architecture

Package / application id `de.lares_app`. Build: AGP 9.5 (built-in Kotlin), Kotlin 2.4, KSP,
version catalog `gradle/libs.versions.toml`. Every source file carries
`SPDX-License-Identifier: GPL-3.0-or-later`.

## Stack
- Kotlin, Jetpack Compose (Material 3), minSdk 26, compile/targetSdk 37, JVM target 17.
- Look: Lares theme (`ui/theme/Theme.kt`: clay orange, olive and teal accents, parchment, logo
  brown) or Material You by setting (`AppSettings.theme`, read once synchronously at activity
  start so the first frame has the right colors); logo colors (parchment icon background, clay-orange "L") in `res/values/colors.xml`. Launcher icon is a pure vector adaptive icon (no PNGs – minSdk 26);
  logo sources in `docs/Logo.svg` / `docs/Logo_long.svg`.
- Hilt (DI), Room (rules, groups, usage, tamper events), typed DataStore (settings + unlock state
  as one JSON file), kotlinx.serialization (state, backup, network payloads).
- Android Keystore (AES-GCM) for secrets: TOTP secret, channel tokens / passwords.
- Networking without extra libraries: `HttpsURLConnection` and an own minimal SMTP client.
- ZXing (QR code), AboutLibraries (license screen).

## Packages
Single `app` module:
- `core/*` (policy, unlock, data, blocking, protection, alerts, time) – pure Kotlin (no Android
  imports), unit-tested with in-memory fakes (`app/src/test/.../testing/Fakes.kt`). Among them:
  - `core/blocking`: `UsageCounter` / `UsageSnapshot` (foreground time per rule / group in the
    current period, a group counts once per tick; carries used time along when a rule changes
    group), `LimitWarnings` (5 / 1 minute warnings), `ForegroundTracker` (foreground app from
    "activity resumed" events, Usage access mode).
  - `core/unlock`: `TotpTransfer` – TOTP secret sealed with the recovery code (AES-GCM) for
    moving it to a new phone via the export.
  - `core/protection`: `PermissionWatch`, `GapCheck`, `ClockCheck`, `SettingsGuard` – pure tamper
    rules; `tamperReportable` (set up and locked).
- `platform` – Android implementations (Room, DataStore, Keystore, clock, app catalog,
  permission checks, network senders, recovery-code sharing).
- `blocking` – Android components for blocking (accessibility service, blocking controller, block
  screen, countdown overlay, device admin receiver).
- `di` – Hilt wiring (`AppModule`), the only place that connects core and platform.
- `ui` – Compose screens and ViewModels.

## Data model
- `Rule(id, type = APP|WEBSITE, target, limitMinutesPerDay?, enabled, groupId?, scheduleId?)`
  (stored with `createdAtMillis` for the order)
- `RuleGroup(id, name, limitMinutesPerDay?, enabled, scheduleId?)` – members are enforced with the
  group's limit, schedule and switch (`Rule.effective()`).
- `Schedule(id, name, windows, outside, outsideMinutes)` with `ScheduleWindow(id, day, startMinute,
  lengthMinutes, mode = BLOCK|TIMER|FREE, minutes, shareGroup?)` – stored as `ScheduleEntity`
  (windows as JSON). A rule / group with `scheduleId` uses it instead of its limit; "always
  blocked" / "daily limit" are evaluated as schedules without windows (`PolicyEngine.restriction`).
- `WindowUsageEntity(key, foregroundMillis, dateEpochDay)` – time per window budget, key
  `"<owner>|<w id | s group>@<start date>"` (owner `r<rule id>` / `g<group id>`); not tied to the
  usage period (a window across the reset keeps its budget), removed two days after the window.
- `UsageEntity(ruleId, periodStart, foregroundMillis)`, `GroupUsageEntity(groupId, periodStart,
  foregroundMillis)` – keyed by usage period start (see `ResetSchedule`).
- `StatsDayEntity(dayStartMillis, usedMillis, blocks, allowedMillis)` (allowed time of the day from
  the limits / timers, `Allowance`), `StatsOwnerEntity(dayStartMillis, owner, kind,
  label, usedMillis)` (schema 3) – usage stats per stats day (= usage period): counted time,
  block screens shown, time per rule / group with its name then. Recorded by `UsageRepository`
  (`DayStats`, flushed with the usage), read by `StatsRepository`; kept until stats are switched
  off (`AppSettings.statsEnabled`), which deletes them.
- `TamperEvent(id, type, timestamp, details, delivered)`
- `AppState` (DataStore): `AppSettings` (setup complete, blocking mode, website blocking,
  protections, reset time + pending change, `AlertChannelConfig` list, countdown / warning
  switches, theme), `TrackedPeriod` (the usage period currently counted, with a clock anchor –
  wall time, monotonic time and boot – kept for the whole boot) and `UnlockState` (method, password hash / encrypted TOTP secret, last
  and highest seen TOTP counter, recovery hash, re-setup flag, failed attempts, lockout, pause,
  unlocked session).
- `AlertChannelConfig(id, type, language, server, address, port, startTls, username, sender,
  secretEncrypted, deliveredUpTo)` – field use per type documented in the class.

Lares is released (1.0.0), so stored data must keep working across updates: the app state (JSON)
only gets new fields with defaults (no removed / renamed fields or enum values). Room exports its
schema to `app/schemas/` (version 1 = 1.0 / 1.1, recorded unchanged); every schema change gets a
new version and a migration – 1 → 2 (1.2, schedules) is an `AutoMigration` (new tables, nullable
columns).

## Implemented

`core/policy`
- `Rule`, `RuleKey`, `RuleGroup` – key = type + normalized target (duplicate detection).
- `UrlMatcher` – URL-bar parsing (scheme / `www.` / port / query stripping, IDN), subdomain and
  case-insensitive path-segment matching, `baseHost()` for display order.
- `PolicyEngine` – (package, URL, `PolicySnapshot`) → `Decision.Allow(counted rules / groups,
  remaining)` or `Decision.Block(reason)`. Order: pause → exempt → always-on → unsupported browser
  → limits.
- `ChangePolicy` – tighten / loosen classification for rules (also inside groups), groups,
  toggles, reset time.
- `ResetSchedule` / `UsagePeriod` – configurable reset; pending change applies after the next
  reset; `advance()` is monotonic (clock set back / time-zone change never grants a new quota).
- `TimedSession` – unlocked mode, pause, wrong-code waiting time on `elapsedRealtime`; on reboot
  either ends (`END`) or starts over (`RESTART`).
- `RuleTemplates` – templates incl. brand colors and display names of template apps.
- `SupportedBrowsers` – browser packages and their address-bar view ids.

`core/unlock`
- `PasswordHasher` – PBKDF2-HMAC-SHA256, `pbkdf2-sha256$iter$salt$hash` format.
- `Totp` (+ `Base32`) – RFC 6238, ±1 step, replay protection via the last used counter.
- `RecoveryCode` – 20 chars Crockford Base32 (100 bits), normalized input.
- `AttemptPolicy` – 3rd wrong code → 1 min waiting time, doubling up to 24 h.
- `UnlockManager` – setup (password / TOTP with confirmation, `completeSetup()` only after the
  recovery code was confirmed), `unlock()`, `lock()`, `startPause()`; slow hashing on
  `Dispatchers.Default`.

`core/data`
- `UnlockGate` – the single check "may this change happen now?" (open before setup, otherwise
  only while unlocked): `check()` for loosening, `checkRuleChange()` for rules / groups (every
  change by default, only loosening with "Only loosening needs the code").
- `RuleRepository`, `SettingsRepository` – every change classified via `ChangePolicy`; a change
  that needs the code while locked → `CodeRequiredException` (UI offers code entry). Backup export
  and add-only import (`Backup.kt`, incl. schedules).
- `ScheduleRepository` – schedules; every change needs the code (`check(LOOSENING)`), only unused
  schedules can be deleted (group members don't count – the group's choice applies to them).
- `SetupRequirements` – which permissions / choices the current settings still need.
- `TamperLog` – tamper events for the alert dispatcher.

`core/alerts`
- `AlertChannelConfig` / `ChannelDraft` (validation), `AlertChannelRepository` (add free, edit /
  delete need the code), `AlertSender` interface.

`platform`
- `DataStoreStateStore`, `KeystoreSecretCipher`, `AndroidClock`, Room stores, `AppCatalog`
  (launchable apps via `<queries>`), `PermissionStatus` (accessibility, usage access, overlay,
  device admin, battery optimization + intents), `NetworkAlertSender` + `SmtpMailer`,
  `AlertMessages` (texts in the channel's language), `RecoveryExport` (clipboard, share sheet – recovery code and rules file),
  `SettingsCache` (theme and "notify guardian" mirrored for synchronous main-thread reads).

`blocking`
- `LaresAccessibilityService` – reports the foreground app (`TYPE_WINDOW_STATE_CHANGED` of
  activities only) and screen on / off; while website blocking is on, reads the address bar of
  supported browsers (nothing else of the window). Hosts the block screen and countdown.
  `BlockingLog` – diagnostics in debuggable builds only.
- `UsageMonitorService` – Usage access mode: foreground service polling `UsageStatsManager`
  (`ForegroundTracker`), hosts block screen and countdown (overlay permission).
  `UsageMonitorStarter` runs it while the mode is chosen. `SystemEvents` – screen / package
  broadcasts for both services.
- `BlockingController` – one-second loop on a single thread: `PolicyEngine` decision for the
  foreground app, time counting via `UsageRepository`, block screen (debounced), countdown overlay
  in the last 5 minutes, optional warnings. Services attach as hosts per mode; the host of the
  chosen mode supplies the foreground app and performs the effects. Active only when setup is
  complete; blocking stays active in unlocked mode.
- `BlockActivity` – full block screen (reason, reset time, "Close", "Go to Lares").
- `TimerOverlay` – countdown pills, one per limit running out, with the app icon (accessibility
  overlay, or application overlay in Usage access mode; not touchable).
- `LaresDeviceAdminReceiver` – "prevent uninstalling"; warns in the disable dialog and reports
  the deactivation (sent at once, queued as fallback).

`platform` (blocking)
- `UsageRepository` – counts in memory, writes to Room at most every 15 s and on period change,
  advances the tracked period via `ResetSchedule.advance()`, drops older periods.
- `InstalledBrowsers` – apps with a generic web-link filter (blocked if unsupported).
- `ExemptApps` – Lares, launchers, dialers, keyboards, system UI, Settings, permission / install
  dialogs (never blocked, hidden when adding rules).
- `ProtectionMonitor` – tamper detection (permissions lost, gaps, boots without Lares, clock /
  time zone), records only while locked; bookkeeping in `ProtectionStore`; `ProtectionReceiver`
  (boot, update, clock, zone), `ProtectionCheckWorker` (every 15 min).
- `AlertDelivery` / `AlertDispatcher` / `AlertWorker` – automatic guardian notifications
  (WorkManager, retries, per-channel cursor, digest messages).
- `LimitNotifier` – warning notifications; permission requested only when a warning is switched
  on, returned via `revokeSelfPermissionOnKill` when all are off.

`ui`
- Usage stats: card on the main screen (`StatsCardView`, last 7 days), stats page (`StatsScreen`,
  tap a bar for its breakdown: `StatsViewModel.select`); the guardian's weekly summary
  (`WeeklySummary`, sent by `ProtectionCheckWorker` at the chosen weekday / time, `lastDue`).
- Chart (`StatsChart.kt`): `StatsChartRenderer` draws on an `android.graphics.Canvas` – in the app
  via the Compose canvas, in the widget into a bitmap. Bars = share of the allowed time, split into
  `ChartSegment`s per rule / group (`StatsOwners.kt`: top 4, "other", private ones merged without
  name; rules / groups switched off now are dropped and the bar shrinks, `BarSplit.shownFraction`);
  colors / icons from `ownerLooks` (template brand color → app icon's average color → letter
  palette). Line = times blocked; left axis percent, right axis blocks.
- Widgets (`widget/LaresWidgets.kt`, Jetpack Glance): "Time left", "Today", "Last 7 days";
  `WidgetData.load` reads everything once per update. `WidgetRefresher` (debounced) is called by
  `BlockingController` when a home screen comes to the front (after saving the counts), on rule /
  state changes, blocks and the daily reset, about once a minute while the screen is on, and when
  leaving Lares.
- "What's new" (`platform/WhatsNew.kt`, `WhatsNewDialog`): after an update, the store changelogs of
  the versions since `AppSettings.lastSeenVersionCode`, copied into `assets/whatsnew/` by the Gradle
  task `generateWhatsNewAssets`; the first setup marks the version as seen.
- Wide screens (tablets, landscape): the main screen puts the info boxes in a left column from
  840 dp (group cards in two columns from 1200 dp; 600–840 dp: info boxes as tiles); the schedule
  editor puts name / "outside" next to the full-height calendar from 600 dp; template and app lists
  become grids (`GridCells.Adaptive`); text screens, lists and setup are centered with a maximum
  width (`readableWidth`, 720 dp; setup 560 dp, block screen 480 dp).
- Setup flow (`SetupMode`: FIRST with welcome + color choice, a skippable 4-page tour (rules, the three modes, schedules, the guardian code), the hand-over to the guardian and the optional blocking-mode choice before the code; icon circles at the bottom show the progress; last page "All set" with a pointer to the browser extension (`finishInfoPending` keeps the setup on screen until it is closed); RECOVERY after the recovery code, CHANGE from the
  settings), main screen (setup issues, status / unlocked / pause cards, groups, single rules),
  add screen (templates, group, apps, website), unlock and pause dialogs, settings (app settings /
  info), notification channel editor, privacy policy, license, open-source libraries.
