# Karoo Extensions

Custom plugins for Hammerhead Karoo bike computers, built on Hammerhead's
[karoo-ext](https://github.com/hammerheadnav/karoo-ext) SDK (v1.1.10). Each plugin is a
small Android app that adds data fields, alerts and button actions to the Karoo.

> **Status:** Fuel Coach is in public beta: tested on a Karoo 2, not yet on a Karoo 3.
> Ride Toolkit is an experiment and isn't released.

**Just want to ride with it?** See [Install Fuel Coach](#install-fuel-coach).

| Extension | What it does |
|---|---|
| [Fuel Coach](#fuel-coach) | Estimates carb burn from power (or heart rate), tells you when and how much to eat. |
| [Ride Toolkit](#ride-toolkit) | W' balance data field. |

## Quick start

The scripts are bash and target Linux (WSL works on Windows). Nothing needs admin rights.

```bash
git clone https://github.com/nigelflippo-debug/karoo-fuel-coach.git
cd karoo-fuel-coach
scripts/setup-toolchain.sh     # JDK 17 + Android SDK into your home folder (once)
source scripts/env.sh          # in every new shell
scripts/build-karoo-ext.sh     # builds the Karoo SDK from source (once per SDK version)
./gradlew test                 # unit tests, no device needed
./gradlew assembleDebug        # builds every extension
```

Each extension's APK ends up in `extensions/<name>/build/outputs/apk/debug/<name>-debug.apk`.

### Toolchain

`scripts/setup-toolchain.sh` installs JDK 17 to `~/.local/share/karoo-toolchain` and the
Android SDK to `~/Android/Sdk`, checking every download against its published
checksum. It asks you to review the Android SDK licences; set
`ACCEPT_ANDROID_LICENSES=1` to accept them without prompting.

### Why karoo-ext is built from source

Hammerhead publishes karoo-ext only to GitHub Packages, which requires a GitHub
token even for public packages. Instead, `scripts/build-karoo-ext.sh` clones the
tagged Apache-2.0 source and builds it into `.deps/m2` (git-ignored), and Gradle
reads it from there. To upgrade the SDK, bump `karooExt` in
`gradle/libs.versions.toml` and rerun the script. If the library hasn't been built,
the build stops and tells you to run it.

## Install Fuel Coach

Download it from the [latest release](https://github.com/nigelflippo-debug/karoo-fuel-coach/releases/latest).

- **Karoo 3:** on your phone, open the release page,
  long-press the `fuel-coach-<version>.apk` link and share it to the Hammerhead
  Companion app, then tap Install on the Karoo. See
  [Hammerhead: Companion App Sideloading](https://support.hammerhead.io/hc/en-us/articles/31576497036827-Companion-App-Sideloading).
- **Karoo 2 (or any Karoo), over USB:** enable USB debugging (see [Installing a development build](#installing-a-development-build)), connect the Karoo to a
  computer with Google's [platform-tools](https://developer.android.com/tools/releases/platform-tools)
  and run `adb install -r fuel-coach-<version>.apk`.

Then:

1. Open Fuel Coach from the Karoo's app list once. It explains the setup: check
   your weight and FTP in your Karoo profile, and pick your gut limit in Settings.
2. Add **Fuel Status** to a ride page (see [After installing](#after-installing)).

Karoo checks the release's `manifest.json` and offers updates when a new version is
published.

## Installing a development build

First enable USB debugging on the Karoo: Settings → About → tap the build number
repeatedly to unlock Developer options, then turn on USB debugging there. The first
time you connect, accept the debugging prompt on the Karoo.

### Karoo plugged into the build machine

On Linux, adb needs permission to open the USB device. Once per machine, add a udev
rule that matches any device exposing an adb interface (USB class ff/42/01):

```bash
echo 'SUBSYSTEM=="usb", ENV{DEVTYPE}=="usb_device", ENV{ID_USB_INTERFACES}=="*:ff4201:*", MODE="0660", GROUP="plugdev"' \
  | sudo tee /etc/udev/rules.d/51-android-adb.rules
sudo udevadm control --reload-rules && sudo udevadm trigger
```

Your user must be in the `plugdev` group (`id` shows it). Then:

```bash
adb devices                                     # the Karoo should be listed
./gradlew :extensions:fuel-coach:installDebug
adb logcat | grep -i -E 'karoo|fuelcoach'       # watch logs
```

### Karoo plugged into another computer

Build on one machine (say a Linux server) and install through a computer the Karoo
is plugged into (say a Windows PC), by forwarding that computer's adb over SSH. Not
yet tested with a Karoo.

1. On the computer with the Karoo, install Google's
   [platform-tools](https://developer.android.com/tools/releases/platform-tools),
   plug in the Karoo and run `adb devices`.
2. On the build server, stop any local adb server: `adb kill-server`.
3. From the computer with the Karoo: `ssh -R 5037:127.0.0.1:5037 you@build-server`.
4. In that SSH session, `adb devices` lists the Karoo, and `installDebug` installs to it.

Use recent platform-tools on both ends: an adb client that finds a different server
version restarts it, which would drop the tunnel.

Debug and release builds share the app ID, and both are signed with the release
key when it's present (see [Releasing](#releasing-fuel-coach)), so a development
build installs over a published one and keeps its settings. Without the key, uninstall
the published app first (`adb uninstall io.github.nigelflippo_debug.fuelcoach`).

### After installing

Edit a ride profile page on the Karoo: the extension's fields appear under its name
(for example "Fuel Coach") in the data field picker. Bonus actions such as
"+20 g carbs" can only be mapped to controller buttons (for example SRAM AXS, via
Sensors → your groupset → Configure Controls → Karoo Action). The Karoo's own
buttons can't trigger them.

## Fuel Coach

Recommends carb intake based on how hard you are actually riding, rather than on a fixed timer.

<table>
  <tr>
    <td><img src="docs/screenshots/fuel-status-compact.png" width="320"
             alt="Fuel Status, full width, 1/5 of the page: EAT IN, TANK 64%, 12 min, green tank bar"></td>
    <td><img src="docs/screenshots/fuel-status-half.png" width="160"
             alt="Fuel Status, half width, 1/5 of the page: EAT IN 12 with the tank bar"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/fuel-status-full.png" width="320"
             alt="Fuel Status, full width, 1/3 of the page: adds Target 85 g/h, burn 120 g/h"></td>
    <td><img src="docs/screenshots/fuel-status-half-tall.png" width="160"
             alt="Fuel Status, half width, 1/2 of the page: EAT IN above a large 12, tank bar, Target 85 g/h"></td>
  </tr>
</table>

*Fuel Status at four slot sizes on a Karoo 2, rendered with sample values by the debug preview gallery.*

How Fuel Status changes during a ride:

| State | Looks like |
|---|---|
| On track: green tank, countdown in minutes | <img src="docs/screenshots/fuel-status-compact.png" width="320" alt="EAT IN 12 min, TANK 64%, green bar"> |
| Easy riding: countdown in hours, tank below 50% turns amber | <img src="docs/screenshots/fuel-status-hours.png" width="320" alt="EAT IN 1h05, TANK 30%, amber bar"> |
| Tank below 25% turns red | <img src="docs/screenshots/fuel-status-critical.png" width="320" alt="EAT IN 8 min, TANK 12%, red bar"> |
| Due now, shown in amber (only with **Count alerts as eaten** off in Settings; otherwise the alert's dose is counted at once) | <img src="docs/screenshots/fuel-status-now.png" width="320" alt="EAT NOW in amber, TANK 41%"> |
| No ride data yet, or no weight/FTP in the profile | <img src="docs/screenshots/fuel-status-waiting.png" width="320" alt="EAT IN --, TANK --, empty bar"> |

**How it estimates carb burn.** Every second of ride time, the plugin:
1. Takes your power, or heart rate converted to equivalent watts when there's no power.
2. Converts watts to calories burned: kcal/h = W × 3600 / 0.22 / 4184 (assuming 22% gross efficiency).
3. Takes the carb share of those calories from your intensity relative to your Karoo FTP: about 30% at 40% FTP, 45% at 55%, 65% at 75%, 80% at 90%, 90% at FTP, and 100% above 110% (`CarbModel.CARB_SHARE_CURVE`).
4. Divides by 4 kcal per gram.

**What it recommends.**
- **Target intake** = 70% of the 10-minute average burn rate, capped at your gut limit
  (Settings: 60, 90 or 120 g/h; default 60).
- **Deficit** grows at the target rate and drops when carbs are counted as eaten. It's capped at +60 g, so ignored alerts don't snowball, and at −60 g, so eating early can't silence alerts for hours.
- **Alert** ("Eat 30 g carbs", with a beep; "Counted as eaten" underneath when it counts
  the amount for you) fires when you're one alert's worth behind
  (Settings: 20, 30 or 40 g; default 30). The amount it asks for is **counted as eaten
  as soon as the alert shows**: Karoo doesn't tell extensions whether an alert was
  dismissed or timed out, so this is the closest signal to "I ate it". Eat what it
  asks. If you log with controller buttons instead, turn **Count alerts as eaten** off
  in Settings; alerts then repeat every 10 minutes until you log something.
- **No food is owed for the first 45 minutes.** Early in a ride your glycogen is full,
  and rides under about an hour need no food, so the deficit only starts growing at
  45 minutes of ride time. The first alert comes after that: about 20 minutes later at
  a 90 g/h target, 35 minutes later at an easy 50 g/h. Food you log before then still
  counts and pushes the first alert back. Eat In counts down through this period.
- **Hard efforts aren't interrupted.** If the last 10 seconds averaged above your FTP
  when an alert is due (a sprint, the steep bit of a climb), it waits until you ease
  off, for at most 3 minutes. Fuel Status shows NOW meanwhile.

<img src="docs/screenshots/eat-alert.png" width="320" alt="Eat alert on a Karoo 2: orange pop-up reading EAT 30 G CARBS">

The burn average starts at zero and settles within the first 45 minutes. In practice:

| Ride (FTP 250 W, 30 g alerts) | Carb burn | Target | Alerts |
|---|---|---|---|
| 150 W endurance (60% FTP) | ~73 g/h | ~51 g/h (under either limit) | first at ~80 min, then about every 35 min |
| 200 W tempo (80% FTP), 60 g/h limit | ~137 g/h | 60 g/h (capped) | first at ~75 min, then every 30 min |
| 200 W tempo (80% FTP), 90 g/h limit | ~137 g/h | 90 g/h (capped) | first at ~65 min, then every 20 min |

**Carb tank.** An estimate of the carbs you can actually use on the bike: glycogen
in your working leg muscles plus your liver. Glycogen in your arms, back and core
can't reach your legs, so this is about two-thirds of what your whole body stores,
and 0% means bonking, not truly empty. It's always derived from your Karoo profile
weight and FTP: 4 g/kg at 2 W/kg FTP, rising linearly to 6 g/kg at 5 W/kg
(`CarbModel.glycogenStoresG`). A 75 kg rider with a 250 W FTP starts with about
367 g; riding at about 130 g/h with nothing eaten, that reaches the red 25% zone in
roughly two hours. The tank drains with estimated burn, refills with what's
counted as eaten, and never shows more than full; up to 60 g eaten beyond full is
banked, since carbs from food are used before glycogen. It assumes you start fed and rested, so read
it as a trend rather than an exact figure. Without a weight or FTP it shows "--".

| Item | Kind | What it does |
|---|---|---|
| **Fuel Status** | graphical field | Minutes until the next eat alert (headline), a carb-tank bar that turns amber below 50% and red below 25%, and target/burn rates plus grams left. It fits itself to the slot: the countdown is as large as the slot allows, the detail line appears from a third of the page's height, half-width slots drop the tank text and "min", and tall narrow slots put the label above the number (see the screenshots above). |
| **Eat In mins** | data field | Minutes until the next eat alert at your current effort; shortens as you ride harder. |
| **Carb Tank %** | data field | Estimated carb stores left. |
| **Carb Burn 3s / 10s / 30s g/h**<br><img src="docs/screenshots/carb-burn-30s.png" width="160" alt="Carb Burn 30s g/h field"> | data fields | Live burn rate over a short window of ride time: the carb cost of the effort you're making now. Each averages the per-second burn, which is more accurate than converting a smoothed power figure because the carb share rises steeply with intensity. Shows "--" with no power or HR. |
| **Carb Target g/h**<br><img src="docs/screenshots/carb-target.png" width="160" alt="Carb Target g/h field"> | data field | Recommended intake rate right now: 70% of your 10-minute average burn, capped at your gut limit (Settings). |
| **Carbs Eaten g** | data field | Total counted as eaten this ride. |
| **Log Food** screen | app | What opening Fuel Coach shows: see [Logging food](#logging-food). Tapping Fuel Status opens it too. |
| **+20 g carbs** / **+40 g carbs** | bonus actions | Log extra food. Needs controller buttons (see [After installing](#after-installing)). |
| **Undo carbs** | bonus action | Removes the last amount counted, including an alert's. |
| FIT fields | ride file | Records deficit and 10-minute burn rate every second, plus carbs burned and eaten for the session (written whenever the ride is paused, which it is before you save). |

### Logging food

Opening Fuel Coach (from the Karoo's app list, or by tapping the Fuel Status field)
shows the Log Food screen, made for a café stop or a quick mid-ride entry with gloves:

- **Top row:** eaten so far, tank and the next-eat countdown, in big numbers (the tank
  turns amber or red as it runs low).
- **Food buttons:** Gel 25 g, Bar 40 g, Drink mix 40 g, Banana 25 g, Pastry 50 g,
  Cola can 35 g. Long-press one to change its grams in 5 g steps (no keyboard needed).
- **Other:** any amount in 5 g steps, then Add.
- **This ride:** everything counted, newest first, with its ride time. Remove any entry
  with ✕, including an alert's automatically counted dose (shown in amber) if you
  didn't eat it.
- **Bottom bar, always visible:** after each add or remove it shows what changed with
  **Undo** for 8 seconds; otherwise **Back to ride**. Opened within 10 minutes of an
  alert that counted its amount, it offers "Skipped the 30 g alert?" with
  **Remove**, so a skipped alert takes one tap.

  <img src="docs/screenshots/log-food-offer.png" width="320" alt="Bottom bar: Skipped the 30 g alert? with a Remove button">
- **Mid-ride shortcut:** opened by tapping Fuel Status, it goes back to the ride by
  itself 6 seconds after your last touch, so logging a gel is two taps: the field,
  then the food. Opened from the app list (say at a café), it stays until you leave.

| Food buttons | This ride's list |
|---|---|
| ![Log Food screen on a Karoo 2: eaten, tank and eat-in numbers, six food buttons, Back to ride bar](docs/screenshots/log-food.png) | ![Log Food screen scrolled: this ride's list with a Gel and a remove button, then Settings](docs/screenshots/log-food-list.png) |

### Settings

Open Fuel Coach and scroll to **Settings**. Four choices, applied straight away (mid-ride
too), with defaults that are safe for most riders:

| Setting | Choices | Default | What it does |
|---|---|---|---|
| **Gut limit** | 60 / 90 / 120 g/h | 60 | The most carbs per hour your gut absorbs. The target follows your effort but never goes above it. 60 suits most riders; 90 needs glucose–fructose products; 120 a trained gut. |
| **Eat alerts** | On / Off | On | Off: no pop-ups or beeps, and nothing is counted automatically. Fuel Status and Eat In still count down and show when you're due. |
| **Alert size** | 20 / 30 / 40 g | 30 | How much each eat alert asks for (about a gel or half a bar at 30 g). Smaller alerts come more often: see below. |
| **Count alerts as eaten** | On / Off | On | Off if you log what you eat yourself (tap Fuel Status, or SRAM AXS buttons), so food isn't counted twice. |

**How often alerts come.** An alert fires each time you fall one alert's worth behind
your target, and you fall behind at the target rate: 70% of your current burn, capped
at your gut limit. So the time between alerts is about alert size ÷ target, and it
changes with your effort mid-ride. At a 60 g/h target, 20 g alerts come about every
20 minutes and 30 g alerts every 30; riding easier stretches both.

**Logging and alerts together.** With alerts counted as eaten, log only food beyond
what the alerts asked for (a café stop, an extra gel). If you ate for an alert, don't
log it again; if you skipped one, remove its amber entry.

Settings also shows the weight and FTP read from your Karoo profile, which carb burn and
the tank depend on.

| Gut limit | Alerts |
|---|---|
| ![Settings on a Karoo 2: gut limit 60, 90 or 120 g/h, 60 selected](docs/screenshots/settings.png) | ![Settings: eat alerts on or off, and alert size 20, 30 or 40 g](docs/screenshots/settings-alerts.png) |

Logging works while the ride is paused, which is when you'd usually be at a café.
While paused or stopped, nothing burns, the countdown and tank hold still, no alerts
fire, and the live Carb Burn fields show "--".

Checked on a Karoo 2: tapping Fuel Status mid-ride opens Log Food and it returns to
the ride by itself (the ride keeps recording); logging, removing, Undo, editing a
preset's grams, and entries surviving an app restart all work. An eat alert fired
mid-ride (from a seeded saved state) shows its pop-up and beep, and Log Food then
lists it in amber with the Remove offer.

The single-number fields are drawn by Karoo in its own style; their screenshots come
from the page editor, which shows 42 as a placeholder value.

State is saved every 30 seconds, so a restart of the app mid-ride resumes where it left off.
Model constants (replacement share, efficiency, deficit limits, bonus-action serving sizes) are in `FuelConfig.kt`; the rider's choices are in Settings (`RiderSettings.kt`).

**Caveat:** carb oxidation varies a lot between riders, depending on training, diet, and
whether you're fasted or fed. Treat the numbers as a guide. If you have lab or
INSCYD-style metabolic testing, put your own curve in `CARB_SHARE_CURVE`.

**Ideas for later** (not started):
- **Tank-low warning:** one alert when the estimated tank drops below 25% on a long ride.
- **End-of-ride summary:** eaten against target, and how low the tank got.

## Ride Toolkit

| Item | Kind | What it does |
|---|---|---|
| **W' Bal %** | data field | Anaerobic capacity left, using the differential W'bal model (Skiba/Clarke). Critical power is your Karoo FTP; W' is `Settings.W_PRIME_J` (default 20 kJ). Updates only while recording, and resets at the start of each ride. |

## Development

```
core/                      shared helpers (Flow adapters, FlowDataType), used by every extension
extensions/fuel-coach/     dynamic fueling: carb burn, intake targets, alerts
extensions/ride-toolkit/   W' balance field
scripts/                   toolchain setup, karoo-ext source build, shell env
```

Each module under `extensions/` builds into its own APK and is installed separately.
Model logic (`CarbModel`, `FuelLedger`, `WPrimeBalance`) is plain Kotlin with unit tests;
the Karoo-facing code is a thin layer on top.

### How Karoo extensions work

A Karoo extension is an ordinary **Android app** (Kotlin, minSdk 23) that runs in its
own process and talks to Karoo OS over IPC. It needs three things:

1. **A service that extends `KarooExtension(id, version)`**, declared in
   `AndroidManifest.xml` with the intent action `io.hammerhead.karooext.KAROO_EXTENSION`.
   That action is how Karoo finds it. The id cannot contain `.`.
2. **`res/xml/extension_info.xml`**, linked from the service's
   `io.hammerhead.karooext.EXTENSION_INFO` meta-data. It declares the extension id,
   its data fields (`<DataType typeId=...>`), and its bonus actions (`<BonusAction actionId=...>`).
   The ids must match the Kotlin code.
3. **A `KarooSystemService`** for talking to the device:
   - `addConsumer<Event>` / `streamDataFlow(...)` reads events and data: ride state,
     user profile (FTP, HR zones, weight, units), laps, location, navigation state,
     saved sensors, and any of about 200 built-in data streams (`DataType.Type.*`:
     power, HR, cadence, grade, climbs, sunset, ...).
   - `dispatch(Effect)` acts on the device: `InRideAlert`, `PlayBeepPattern`,
     `SystemNotification`, `MarkLap`, `PauseRide`/`ResumeRide`, page/zoom changes,
     simulated button presses, and `MakeHttpRequest` (keep requests under about
     100 KB; they go over Wi-Fi or through the phone).

What an extension can contribute:

| Capability | API | Example |
|---|---|---|
| Numeric data field | `DataTypeImpl.startStream` | W' balance, Eat In mins |
| Graphical data field | `DataTypeImpl.startView`, sending `RemoteViews` (Glance, or a bitmap) | Fuel Status (Fuel Coach) |
| Bonus action (button or control-center mappable) | `onBonusAction` | "+20 g carbs" (Fuel Coach) |
| In-ride alerts and beeps | `InRideAlert`, `PlayBeepPattern` | fueling alerts (Fuel Coach) |
| Map layer | `startMap`: `ShowSymbols`, `ShowPolyline` | POIs, route overlays |
| FIT file fields | `startFit`: `WriteToRecordMesg`, `WriteToSessionMesg`, `DeveloperField` | carb deficit and totals (Fuel Coach) |
| Sensors | `startScan`, `connectDevice` (BLE/ANT, with `RequestBluetooth`/`RequestAnt`) | new sensor types |

The best reference is the [sample app](https://github.com/hammerheadnav/karoo-ext/tree/master/app/src/main/kotlin/io/hammerhead/sampleext/extension),
along with the [API docs](https://hammerheadnav.github.io/karoo-ext/index.html).

### Screenshots

README screenshots live in `docs/screenshots/` and come straight from the device.
Debug builds of Fuel Coach include a preview gallery that renders Fuel Status, with
the same code Karoo uses, at any slot sizes and states, which is how to check a
layout change at every size without rearranging ride pages:

```bash
scripts/fuel-status-gallery.sh 60,30 10,12,15,20,30,40 normal,now,hours,critical,unknown,long
scripts/fuel-status-gallery.sh 60 12,20 normal false     # no captions: slots stacked from y=0
scripts/screenshot.sh fuel-status-full 126 328          # name, then crop rows [top, bottom) [left right]
adb shell input keyevent KEYCODE_BACK                   # close the gallery
```

Retake the affected screenshots whenever a field's visuals change, in the same commit.

### Adding another extension

1. Copy `extensions/ride-toolkit` to `extensions/<name>`. Change `namespace`,
   `applicationId` and the Kotlin package.
2. Add `include(":extensions:<name>")` to `settings.gradle.kts`.
3. Choose a new extension id (no dots). Set it in both the `KarooExtension(...)`
   constructor and `extension_info.xml`, and replace the data types and actions.

### Things that are easy to get wrong

- **Streams start and stop with the UI.** A field's `startStream` runs only while a
  page showing that field is on screen. Keep ride-long state (totals, timers) in a
  tracker owned by the extension service, and have the field observe it. That is
  what `FlowDataType` and `WPrimeTracker` do.
- Extension values display at **integer precision** unless the field's view sends
  `UpdateNumericConfig(formatDataTypeId = DataType.Type.X)`, which borrows a
  built-in type's precision and unit conversion.
- `ELAPSED_TIME` is in milliseconds of recording time (pauses excluded). `RIDE_TIME` includes pauses.
- `dispatch()` returns false, and drops the effect, if the system service hasn't connected yet.
- **Give every `InRideAlert` a new `id`.** Karoo (seen on a Karoo 2) silently drops an
  alert whose id it has already shown: only the beep plays. Fuel Coach adds a timestamp.
- Kotlin inlines `BuildConfig` constants, so an incremental build can keep an old
  `VERSION_NAME` in classes that weren't recompiled. The release script builds clean.
- Bump `versionCode` on every release. Karoo uses it to decide when to update.

## Releasing Fuel Coach

Releases go to the public repo
[karoo-fuel-coach](https://github.com/nigelflippo-debug/karoo-fuel-coach), one GitHub
release per version with the signed APK and a `manifest.json` attached.

1. Bump `versionCode` and `versionName` in `extensions/fuel-coach/build.gradle.kts`.
   Karoo offers an update only when `versionCode` goes up.
2. Write `extensions/fuel-coach/release-notes/<version>.md`.
3. Commit, then run `scripts/release-fuel-coach.sh --dry-run` to build and check the
   files, and `scripts/release-fuel-coach.sh` to publish.

The script refuses to publish unless the APK is signed with the release key
(`signingCertSha256` in `extensions/fuel-coach/store.json`). It writes `manifest.json`
(`KarooAppManifest`) from `store.json` and the release notes, copies a snapshot of the
committed source to the public repo as a single commit under your GitHub no-reply
address, creates release `v<version>`, and then checks that
`releases/latest/download/manifest.json` serves the new version. That URL is the
`io.hammerhead.karooext.MANIFEST_URL` in the app's Android manifest, which is how
Karoo finds updates. `latestApkUrl` uses the versioned download URL because Karoo
follows only one redirect.

**Source and landing page only.** `scripts/release-fuel-coach.sh --source-only` copies
the committed source to the public repo without a new release (Karoo users see no
update). The landing page is `docs/index.html`, using the same screenshots as this
README; with GitHub Pages serving the public repo's `main` branch `/docs` folder, it's
at https://nigelflippo-debug.github.io/karoo-fuel-coach/.

**The release key** lives outside the repo, in
`~/.config/karoo-signing/fuel-coach-release.jks` with its passwords in
`fuel-coach-release.properties` next to it (or set `FUEL_COACH_SIGNING` to another
properties file). Every update must be signed with it, so keep a backup somewhere
safe: if it's lost, existing installs can't be updated and riders would have to
uninstall and reinstall.

**Hammerhead's Extension Library.** Listing in Hammerhead's own library is separate:
it needs a Hammerhead developer account and their SDK licence agreement
([developer self-service](https://support.hammerhead.io/hc/en-us/articles/53739708787099-Extensions-Self-Service-for-Developers),
[developer platform](https://shop.sram.com/pages/hammerhead-developer-platform)).

## Licence

[Apache License 2.0](LICENSE).

## References

- SDK: https://github.com/hammerheadnav/karoo-ext and its [docs](https://hammerheadnav.github.io/karoo-ext/index.html)
- Template: https://github.com/hammerheadnav/karoo-ext-template
- Developer forum: https://support.hammerhead.io/hc/en-us/community/topics/31298804001435-Hammerhead-Extensions-Developers
- Community extensions to learn from: [karoo-headwind](https://github.com/timklge/karoo-headwind),
  [karoo-powerbar](https://github.com/timklge/karoo-powerbar), [karoo-routegraph](https://github.com/timklge/karoo-routegraph), [ki2](https://github.com/valterc/ki2)
