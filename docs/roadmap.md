# Roadmap

Where Lares stands and what comes next. Finished work is described in more detail in
[Architecture](architecture.md) ("Implemented").

| Version | Theme | Status |
|---|---|---|
| [1.0.0](#version-100--first-release-released) | First release: app and website blocking, guardian code, protection | Released on Google Play (2026-11-15) |
| [1.1](#version-11--blocking-gaps-sharing-french-released) | Blocking gaps, multiple countdowns, sharing, French | Released on Google Play |
| [1.2](#version-12--schedules-released) | Schedules (time windows per weekday), code for every rule change | Released on Google Play |
| [1.3](#version-13--stats--widgets-released) | Usage stats, weekly summary for the guardian, widgets, "What's new" | Released on Google Play |
| [1.4](#version-14--sync--linux-companion-planned) | Sync between devices, Linux companion | Planned |
| [1.5](#version-15--pause-code-planned) | Pause code (second TOTP for short pauses) | Planned |
| [Later](#later--ideas) | Ideas | To be decided |

## Version 1.0.0 – first release (released)
- **Blocking:** app blocking in Accessibility mode (foreground detection, block screen, daily
  limits incl. groups, countdown overlay, optional warnings, exempt apps); website blocking
  (address bar of supported browsers, unsupported browsers blocked); Usage access mode
  (foreground service polling `UsageStatsManager`, block screen and countdown via the overlay
  permission).
- **Protection & notifications:** restart after reboot / update, settings guard, tamper detection
  (permissions lost, clock / time zone changed, gaps, boots without Lares), uninstall-protection
  reporting, automatic sending to the guardian channels with retries.
- **Design:** adaptive and themed icon, wordmark, Lares theme or wallpaper colors (own setup
  screen with previews), usage bars, empty state, icons for all settings entries.
- **Release:** full review pass, versioning and release signing ([Distribution](distribution.md)),
  GitHub Pages (privacy policy, page for blocked websites), store listing EN / DE and Play Console
  declarations ([Play Console](play-console.md)), `README.md` and `CONTRIBUTING.md`, device test
  (Motorola), tag `v1.0.0`.
- **F-Droid:** rejected for now (projects need more than three months of development history;
  reviewers saw no new features over similar apps). Recipe kept in `docs/fdroid/de.lares_app.yml`.

## Version 1.1 – blocking gaps, sharing, French (released)
**Blocking**
- Picture-in-picture and split screen: the other visible windows are checked too (Accessibility
  mode), incl. the address of a browser in the other half.
- Block screen: "Available again at midnight" when the limits restart at 00:00.
- Website rule paths: repeated slashes and percent-encoding are normalized before matching.

**Countdown & warnings**
- Several countdown pills at once (one per limit, stacked, with the app icon).
- One warning notification per limit that follows the remaining time (also when it grows again).

**Setup & main screen**
- Setup: blocking mode on its own page, with website blocking and the protections switchable
  there; "Back" on every page.
- Main screen: info box while website blocking is off ("Turn on" / "Change app blocking mode",
  "Dismiss"; shown again after website blocking was on in between).
- Info boxes as tiles on wide screens (2 columns from 600 dp, 3 from 1200 dp).

**Rules export & import**
- Export: save as a file or share (share sheet); greyed out without rules.
- Authenticator (TOTP) code can move to a new phone with the export, encrypted with the recovery
  code ("Include authenticator code"; "Restore from export" in the first setup). On import into a
  set-up phone the guardian chooses: keep the current code or use the file's.

**Policy**
- Broadening a website rule (`youtube.com/shorts` → `youtube.com`) and cancelling a pending
  reset-time change no longer need the code. Switching the blocking mode keeps needing it.

**Languages & cleanups**
- French translation (app and store texts).
- No blocking main-thread reads of the settings (small settings mirror), duplicate strings merged,
  proper plurals in the import result.

### Decided against (for now)
- Detecting a supported browser whose address bar can't be read (view id changed by an update) –
  known limit in [Blocking](blocking.md).
- Block screen over only one half of a split screen – not possible reliably.

## Version 1.2 – schedules (released)
**Done**
- Daily reset always at the set time: the clock-forward check uses a clock anchor per boot (before,
  the reset could come hours late if a period was first noticed late, e.g. phone unused around
  midnight).
- Code for every rule change by default, with the setting "Only loosening needs the code" (see
  below).
- Schedules (see below): model, evaluation, window budgets, Room 1 → 2 (auto migration, schema
  export), export / import, change policy, schedule list and week-view editor (drag to move /
  resize, "now" line, shared timers, several days at once, cancel with confirmation), mode selection with
  the schedule dropdown, state on the main and block screens.
- First setup: welcome screen with the color choice, then a short skippable tour (what Lares blocks,
  always blocked / daily limit / schedule, schedules, the guardian code) before the guardian takes
  over; icon circles at the bottom show where you are in the setup.
- Browser extension ([Lares Browser Edition](https://github.com/Irgendwer008/Lares-BrowserEdition),
  separate project): mentioned on the last setup page ("All set"), in Settings → Info, in the
  README and the store descriptions.
- Taken over from the browser extension: window dialog with several days at once (instead of "copy
  to"), timers that already share a budget offered as one option, drawing a window by long-press
  + drag (within one day), live snapping while moving / resizing, tour as numbered circles in the
  progress row. Interop test: a rules file in the extension's format must import (and re-export)
  unchanged.
- Tablets and landscape: info boxes in a left column, schedule editor with the fields next to the
  calendar, grids in the add screen, group cards in two columns on very wide screens, readable
  maximum widths for text screens, setup and the block screen.

**Schedules** (decided 2026-11-25)
- **Mode per rule / group:** *Always blocked*, *Daily limit* or *Schedule* (dropdown with the
  schedule's name and a short summary). Rules in a group follow the group's mode, as with limits
  today. Internally the first two are schedules without windows; in the export they stay in the
  existing fields (`limitMinutesPerDay`), so older versions keep reading them.
- **Schedules are stored separately** (own list, named) and can be picked by any number of rules
  and groups.
- **Per weekday** a list of time windows (a window can be put on several days at once). A window may cross midnight
  and then belongs to its start day (e.g. Mon 22:00–07:00).
- **Window modes:** *full block*, *timer* (minutes within the window) or *free*.
- **Outside the windows:** set per schedule – free, full block, or a timer for all time outside the
  windows that day.
- **Timers:** each window has its own budget by default; a window's timer can be combined with
  other windows *of the same day* (shared budget). The "outside" timer stays separate. Window
  budgets belong to the window (a window across the reset keeps its budget); the "outside" timer
  restarts at the daily reset.
- **Code:** every change to schedules needs the code – creating, editing and deleting, whether a
  schedule is used or not, and also with the "only loosening" setting below. Only unused
  schedules can be deleted (the dialog lists who uses one).
- **Export:** additive – a `schedules` list and an optional schedule reference (by name) on rules
  and groups; rules with a schedule also carry `limitMinutesPerDay = null` (always blocked) as the
  fallback for 1.0 / 1.1.
- **Editor – week view like a calendar app:** all seven weekdays side by side (columns Mon–Sun,
  first day of the week from the locale), a vertical time axis 00–24 (scrollable), windows as
  colored blocks by mode (full block / timer / free, with the minutes on timer blocks), the
  "outside" mode as the background shade. A window crossing midnight continues at the top of the
  next day's column.
  - A thin "now" line marks the current time in today's column (moves along while the editor is
    open), and the view opens scrolled to it.
  - Tap an empty spot → new window there, or long-press and drag to draw one (within the day,
    stops at neighbours); tap a block → edit (days – several at once, start, end, mode, minutes,
    shared with which windows of the same day – shared timers get the same marker), delete.
  - Move by long-press and drag, resize by long-press on the block's top / bottom edge (snaps to
    15 minutes and day columns while dragging).
  - Edits are collected and saved together (needs the code); "Cancel" discards all changes at any
    time (after a confirmation).
- **Display:** main screen and block screen show the current window ("blocked until 17:00",
  "Timer until 17:00" with a usage bar).
- **Data:** Room schema 1 → 2 with a migration (first schema change; export the schema from now
  on).

**Code for every rule change** (decided 2026-11-25)
- New default: every rule change – adding, editing, deleting, enabling / disabling rules and
  groups, picking a schedule – needs the guardian code (or unlocked mode).
- Settings switch (changing it needs the code): "Only loosening needs the code" – the behavior up
  to 1.1 (tightening free). There, switching a rule to *Always blocked* is free; any other mode or
  schedule switch needs the code.

## Version 1.3 – stats & widgets (released)
**1.3.1** (fixes): widgets merged by R8 (all showed "Time left" – keep rule in
`app/keep-rules.pro`); home screen of gesture launchers recognized from the window list
(Accessibility mode), so the closed app stops counting.

**Usage stats** (decided 2026-12-14) – done
- Recorded per stats day (= usage period, so a day starts at the reset time): only time counted
  toward limits and timers, time per rule / group (with its name), how often a block screen was
  shown, and the day's allowed time (limits and timers). Room schema 2 → 3 (`stats_days`,
  `stats_owners`), kept forever.
- Main screen: card below the info boxes (on wide screens at the end of the info column) – the last
  7 days as a chart (bars: share of the allowed time used, split into the rules / groups behind it
  with their colors and app icons; line: times blocked; an axis for each; rules / groups switched
  off now are left out), change against the 7 days before. Tap → stats page (7 days / 30 days /
  all; per day or week; time per rule / group with icons; tap a bar for that day's / week's
  breakdown).
- Switch on the setup's blocking-mode page (default on) and in Settings → Blocking. On: like a rule
  change (needs the code unless "only loosening needs the code"); off: always needs the code and
  deletes the history (after a confirmation).
- "Private apps" (Settings → Usage stats, or the "Private" switch in a rule's / group's dialog):
  still recorded in full and counted in the totals, but never shown by name (stats page, "Time
  left" widget). Only while unlocked; every change needs the code.
- Weekly summary for the guardian (optional, off by default; Settings → Protection): totals only,
  through the notification channels, on a chosen weekday and time (default Sunday 18:00); on is
  free, off and changing the time need the code.
  Needs usage stats and "Notify guardian".

**"What's new" dialog** – done
- After an update (first start of a new version), a dialog over the main screen shows the version's
  highlights – the store "What's new" texts, copied into the app by the build
  (`generateWhatsNewAssets`, `assets/whatsnew/<locale>/<versionCode>.txt`) – newest first if
  versions were skipped, with "All changes" (changelog page). Not after a fresh install (the setup
  marks the version as seen); updates from 1.2 and older are recognized by the completed setup.
  Also in Settings → What's new. `AppSettings.lastSeenVersionCode`.

**Widgets** (Jetpack Glance) – done
- "Time left": rules / groups with a limit or schedule, what runs out first on top, with bars;
  small size = only the first.
- "Today": time today, times blocked, protection status (protected / unlocked / paused).
- "Last 7 days": the stats card's chart (drawn as an image, the same renderer as in the app).
- Lares or wallpaper colors like the app, on the main screen's background; a tap opens Lares ("Last 7 days": the stats page);
  refreshed when the home screen comes up (after saving the latest counts), on rule / schedule /
  pause / unlock changes, blocks and the daily reset, about once a minute while the screen is on,
  and when leaving Lares; otherwise every 30 minutes.

## Version 1.4 – sync & Linux companion (planned)
Share rules and used time between several devices (e.g. phone and Linux laptops), without a
server of Lares' own: through an MQTT broker the user configures (own server or one they choose),
end-to-end encrypted.

**Carried over from 1.1 – 1.3**
- **Device tests** on other manufacturers (Samsung, Pixel, Xiaomi): add their settings packages
  (e.g. Samsung's `com.samsung.accessibility`, Huawei / Honor's system manager), verify the
  address-bar ids and the settings-page detection, test Usage access mode with aggressive
  background limits.
- **Android 13+ "active apps" panel** (quick settings) can stop Usage access mode: detect it
  faster than the gap check, and point users to Accessibility mode.
- **Device-admin policy** check (Google Play).
- **Room migration test** (1 → 2 → 3 with data) – no instrumented tests yet; at least install the
  previous version, add rules / groups, then update on a device.

**Design**
- **One counter per device, never a shared total:** each device publishes only its own used time
  per rule / group and usage period; every device adds up all counters and applies the limit to
  the sum (no conflicts – nobody overwrites another device's value). MQTT *retained* messages keep
  each device's latest value on the broker, so a device coming online has them right away.
- **Rules from the phone:** the phone stays the source of truth; it publishes the rule set
  (signed). Loosening still only happens on the phone, with the guardian code.
- **End-to-end encryption:** all devices share a key, handed over once by QR code when a device
  is paired. The broker only sees ciphertext, a random topic and timing – not what is blocked or
  how long anything was used.
- **No permanent connection on Android:** connect briefly about once a minute while the screen is
  on (publish own counter, read the others), plus an extra check when a limit is close.
- **Linux companion** (separate small project, e.g. Python or Rust + systemd): reads the rules,
  enforces them via browser policies (Firefox `WebsiteFilter`, Chromium `URLBlocklist` in `/etc/`,
  paths included) or `/etc/hosts` (domains only), and publishes the time the browser spends on
  matching sites. Time limits on Linux: start with "always blocked", add limits later.

**To decide**
- **Offline:** a device without connection only knows the others' last values, so a limit can be
  exceeded a little. Report a sync that fails for a long time (broker blocked, offline) to the
  guardian as a tamper event? Block completely without sync (stricter, annoying with bad
  reception)?
- **Library or own client:** Eclipse Paho / HiveMQ MQTT client (FOSS, more size) or a minimal own
  MQTT client over TLS (only connect, publish, subscribe, retain are needed).
- **ntfy as a second transport** (already supported for notifications, plain HTTPS: publish to a
  topic, read back with `since`; messages are cached for a limited time, enough if every device
  publishes regularly).
- **Known limit:** whoever controls a device with the key can in theory send lower values or
  block the broker; on an own Linux machine the user is root. Protection against impulses, not
  against determined bypassing – the guardian would have to hold the admin password for more.

## Version 1.5 – pause code (planned)
**Pause code** (second TOTP)
- An extra authenticator code, set up by the guardian while unlocked (second entry in the
  authenticator app, own secret). Given to the user, it allows a short pause (e.g. 5–15 min,
  length set by the guardian) of the blocking – no rule or settings changes.
- Each code works once (TOTP counter as today); the pause ends on its own, and the guardian can
  be notified when it's used (guardian channels).
- To decide: pause everything or only the app / website that is blocked right now; a maximum per
  day; does pause time count toward the limits; the export (move it like the guardian TOTP?).

## Later – ideas
- Open-count limits.
- A protection log in the app (the tamper events Lares recorded), visible while unlocked.
- More languages via contributed translations.
- Feedback from the first users.
- F-Droid: apply again once the project has a longer history.
