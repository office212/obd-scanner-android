<div align="center">

<img src="docs/assets/app-icon.svg" width="88" height="88" alt="OBD Scanner app icon: a green gauge arc with a white needle">

# OBD Scanner for Android

### The OBD-II scanner that separates driving fuel from idling fuel.

For drivers with an ELM327 WiFi adapter who want the check engine light explained in plain language
and want to see what waiting with the engine running costs them. Offline, with no ads and no account.

[![Latest release](https://img.shields.io/github/v/release/office212/obd-scanner-android?label=release&color=4FD1A5)](https://github.com/office212/obd-scanner-android/releases/latest)
[![CI](https://github.com/office212/obd-scanner-android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/office212/obd-scanner-android/actions/workflows/ci.yml)
[![Android 8.0 or newer](https://img.shields.io/badge/Android-8.0%2B-4FD1A5)](#get-started)
[![License: MIT](https://img.shields.io/badge/license-MIT-4FD1A5)](LICENSE)

## [⬇&nbsp; Download the latest APK](https://github.com/office212/obd-scanner-android/releases/latest)

[No car nearby? Use the simulator](#try-it-without-a-car) &nbsp;·&nbsp; [Supported adapter](#get-started) &nbsp;·&nbsp; [Build from source](#for-developers)

<br>

<img src="docs/screenshots/01_dashboard_live.png" width="31%" alt="Live dashboard: speed and RPM gauges, instant and trip fuel economy, coolant, battery, throttle and engine load, under a banner that marks the data as simulated">&nbsp;
<img src="docs/screenshots/03_trips_day.png" width="31%" alt="Trips for one day: driving economy, idling fuel and true total shown as three separate numbers, with an idling stop listed between two trips">&nbsp;
<img src="docs/screenshots/07_codes.png" width="31%" alt="Trouble code P0171 explained: system too lean, medium urgency, common causes and what to do">

<sub>Real screens from the app. Every number comes from the built-in simulator, not from a real car.</sub>

</div>

<details>
<summary>עברית — תקציר</summary>
<br>
<div dir="rtl">

סורק OBD-II לאנדרואיד שעובד עם מתאמי ELM327 WiFi, ובראשם Vgate iCar2 WiFi. הוא מציג נתוני מנוע בזמן אמת, מסביר קודי
תקלה בשפה פשוטה, ומפריד בין הדלק שנשרף בנסיעה לבין הדלק שנשרף בעמידה עם מנוע פועל.

האפליקציה כולה מתורגמת לעברית, מימין לשמאל, ותומכת ביחידות מטריות. בלי פרסומות, בלי חשבון ובלי ענן.
[להורדת הגרסה האחרונה](https://github.com/office212/obd-scanner-android/releases/latest).

</div>
</details>

## Your average MPG is hiding the idling

A car's average economy folds long stops into one number, so a day with a lot of waiting looks bad even when the driving
was efficient. OBD Scanner keeps three numbers apart on the dashboard and in every trip, day and week:

| | What it counts |
|---|---|
| **Driving** | Economy while driving. Traffic lights and traffic jams count as driving. |
| **Idling** | Fuel and money burned in long stops with the engine running. |
| **True total** | Everything the engine burned. |

A stop becomes idling after 90 seconds by default, and you can set the threshold per vehicle. Once a stop passes it,
the whole stop is counted as idling from its first second.

## What you can do with it

**Read the check engine light without a search engine.**
Scan stored, pending and permanent codes for each module, with freeze frames. An explained code gives its meaning,
urgency, common causes and advice.<br>
<sub>Proof: 199 generic codes have explanations written for this project, in English and Hebrew. Another 9,359 have an
English title from OBDex. Anything else is labelled unknown, not guessed.</sub>

**See whether the car is ready for inspection.**
The app reads every emissions monitor and checks the result against the New York State inspection rule, with
drive-cycle tips for monitors that are not ready.<br>
<sub>Proof: [`EmissionsAdvisor.kt`](domain/src/main/kotlin/app/obdscanner/domain/readiness/EmissionsAdvisor.kt) allows two
incomplete monitors for model years 1996–2000 and one for 2001 and newer.</sub>

**Watch the engine live, arranged your way.**
Speed, RPM, instant and trip economy, coolant, battery, throttle, load, intake temperature and fuel level. Gauges can be
reordered or hidden.<br>
<sub>Proof: the connection runs in a foreground service, so recording continues with the screen off.</sub>

**Keep a trip history that never leaves the phone.**
Day and week views, a route for each trip, and CSV export when you want the data elsewhere.<br>
<sub>Proof: routes are drawn on a canvas from recorded points, without map tiles, so no map server is contacted.</sub>

**Make the fuel estimate match the pump.**
Log your fill-ups and the app compares them with its own estimate, then suggests a calibration factor.<br>
<sub>Proof: until two full fill-ups calibrate it, estimated figures carry a ≈ mark in the interface.</sub>

<a id="try-it-without-a-car"></a>
**Try it without a car.**
Tap **Try the simulator** on the first screen and most of the app runs against a simulated car.<br>
<sub>Proof: the simulator answers through an ELM327 emulator. Its data is labelled as simulated and kept in a separate
vehicle profile.</sub>

<details>
<summary><b>Everything else in the app</b></summary>
<br>

- **Eco coach:** trip score, harsh acceleration and braking, idle alerts and cold-engine guidance.
- **Engine guardian:** warnings for overheating, charging problems, low battery and low fuel.
- **Fuel-waste hints:** evidence-based observations such as lean or rich fuel trims or a thermostat that may be stuck
  open.
- **Vehicle profiles:** separate trips, fuel log, odometer and settings for each car, matched automatically by VIN.
- **Tools:** HUD mode, 0–60 mph / 0–100 km/h timer, G meter, estimated power, shift light and an expert terminal.
- **Languages and units:** English and Hebrew (right to left), imperial and metric.

</details>

## More screens

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/04_trips_week.png" width="240" alt="Week view: driving and idling totals with a bar chart of fuel per day"></td>
    <td align="center" width="33%"><img src="docs/screenshots/05_trip_detail.png" width="240" alt="Trip details: driving, idling and true total for one trip, with its route drawn without a map"></td>
    <td align="center" width="33%"><img src="docs/screenshots/10_readiness.png" width="240" alt="Emissions readiness: New York inspection outlook and the state of each monitor"></td>
  </tr>
  <tr>
    <td align="center"><b>Week</b><br><sub>Driving and idling fuel, day by day.</sub></td>
    <td align="center"><b>Trip details</b><br><sub>One trip, with its route drawn offline.</sub></td>
    <td align="center"><b>Emissions readiness</b><br><sub>Each monitor, and the inspection outlook.</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/06_fuel.png" width="240" alt="Fuel log: calibration status, fuel price, measured economy against the app estimate, and fill-ups"></td>
    <td align="center"><img src="docs/screenshots/17_hud.png" width="240" alt="HUD mode: speed, RPM and fuel rate mirrored left to right for a windshield reflection"></td>
    <td align="center"><img src="docs/screenshots/he_01_dashboard.png" width="240" alt="The live dashboard in Hebrew, laid out right to left with metric units"></td>
  </tr>
  <tr>
    <td align="center"><b>Fuel log</b><br><sub>Fill-ups against the app's estimate.</sub></td>
    <td align="center"><b>HUD</b><br><sub>Mirrored, to reflect in the windshield.</sub></td>
    <td align="center"><b>Hebrew</b><br><sub>The same dashboard, right to left.</sub></td>
  </tr>
</table>

## Get started

You need an Android phone running 8.0 or newer and a **Vgate iCar2 WiFi (ELM327)** adapter. Other ELM327 WiFi adapters
that accept a TCP connection may also work. Bluetooth and USB adapters are not supported.

1. **Install.** [Download the APK](https://github.com/office212/obd-scanner-android/releases/latest) from the latest
   release and open it on the phone. Android will ask you to allow the install.
2. **Join the adapter.** Plug it into the OBD port, turn the ignition on, and join its WiFi network in Android's
   settings, usually `V-LINK` or `WiFiOBD`. If Android says it has no internet, dismiss the message and do not choose
   to stay connected.
3. **Connect.** Close other OBD apps, because the adapter accepts one connection at a time. Open the app and tap
   **Connect**.

The default address is `192.168.0.10:35000`; you can change it in Settings. Mobile data keeps working, because only
the app's own socket is tied to the adapter's WiFi network. If a connection fails, **More → Connection diagnostics**
shows each step with the adapter's raw answer.

## What it will not do

**It keeps your data on the phone.**

- No ads, no accounts, no analytics, no cloud. Data leaves the phone only when you export or share it.
- The internet permission is used only for the local connection to the adapter.
- Location is optional. It draws trip routes and lets a connection report include the WiFi network's name.
- Cloud backup is disabled.

**It does not change your car.**

- The app is read-only by default. Its one built-in write is **Clear codes**, which asks for confirmation, saves the
  codes first and logs the action.
- The expert terminal can send raw commands. Those that can change the car need a second confirmation and are logged.
- The app does not change odometers, immobilizers, emissions systems or engine tuning.

**It has limits, and here they are.**

- This is an early release: version 0.2.4 is the first public one.
- It is built for one adapter, the Vgate iCar2 WiFi. No Bluetooth, no USB, Android only.
- Fuel figures are estimates. Expect an error of about 5–10% with an airflow (MAF) sensor and about 15% with manifold
  pressure until two full fill-ups calibrate it.
- Diesel cars that do not report a fuel rate are not estimated.
- Manufacturer-specific trouble codes are not explained. They are labelled unknown.
- The inspection outlook follows the New York State rule only. The inspection station decides.

Do not operate the app while driving. Its results are guidance, not a replacement for a qualified mechanic.

## Questions

<details>
<summary><b>What does it cost?</b></summary>
<br>

Nothing. The app is open source under the MIT License, has no ads and needs no account. You do need to buy an adapter.

</details>

<details>
<summary><b>Does it need an internet connection?</b></summary>
<br>

No. The app talks only to the adapter over its local WiFi network. Your mobile data keeps working for other apps
while it is connected.

</details>

<details>
<summary><b>Will my adapter work?</b></summary>
<br>

The app targets the Vgate iCar2 WiFi. Other ELM327 WiFi adapters that accept a TCP connection may also work, and
Settings can try other common ELM327 WiFi addresses if the default fails. Bluetooth and USB adapters are not supported.

</details>

<details>
<summary><b>How accurate is the fuel estimate?</b></summary>
<br>

Most cars do not report fuel use directly. The app uses the car's own fuel rate when available, then airflow (MAF),
then manifold pressure. Expect an error of about 5–10% with MAF and about 15% with manifold pressure until two full
fill-ups calibrate it. Diesel cars that do not report a fuel rate are not estimated.

</details>

<details>
<summary><b>Can it harm the car?</b></summary>
<br>

Reading is the default. The only built-in write is **Clear codes**, which also resets the readiness monitors, so the
app asks first, saves the codes and logs the action. The expert terminal sends what you type; commands that can change
the car need a second confirmation.

</details>

<details>
<summary><b>Why does Android treat my own build as a different app?</b></summary>
<br>

Release APKs use the package `app.obdscanner`. Builds from the downloads repo and local debug builds use
`app.obdscanner.debug`, so Android treats a release as a separate app and does not carry over existing data.

A local build is signed with your own debug key, so it cannot update a copy installed from the downloads repo.
Uninstalling that copy first deletes its data, so export anything you want to keep.

</details>

## For developers

Kotlin, Jetpack Compose, Material 3, Room, and Coroutines/Flow, in three modules:

| Module | Contents |
|---|---|
| `obd` | Pure Kotlin: ELM327 session, frame parser, PID, trouble code and VIN decoding, TCP link, simulator |
| `domain` | Pure Kotlin: trip segmentation, fuel estimation, eco coach, engine guardian, trouble code texts |
| `app` | Android: Compose screens, Room database, foreground service, WiFi binding, export |

Build a debug APK with JDK 17 or newer and the Android SDK with platform 35. Point `ANDROID_HOME` at the SDK, or open
the project in Android Studio.

```sh
git clone https://github.com/office212/obd-scanner-android.git
cd obd-scanner-android
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. No signing setup is needed. To see the app without
a car, tap **Try the simulator** on the first screen.

Run the tests and lint:

```sh
./gradlew test
./gradlew :app:lintDebug
```

<details>
<summary><b>Good places to start reading</b></summary>
<br>

- [`TripSegmenter.kt`](domain/src/main/kotlin/app/obdscanner/domain/trip/TripSegmenter.kt) splits driving from idling.
- [`FuelRateEstimator.kt`](domain/src/main/kotlin/app/obdscanner/domain/fuel/FuelRateEstimator.kt) works out fuel use.
- [`FrameParser.kt`](obd/src/main/kotlin/app/obdscanner/obd/elm/FrameParser.kt) decodes single and multi-frame answers.
- [`WifiNetworkBinder.kt`](app/src/main/java/app/obdscanner/connection/WifiNetworkBinder.kt) reaches the adapter while
  mobile data stays on.

</details>

<details>
<summary><b>Release signing (optional)</b></summary>
<br>

`./gradlew :app:assembleRelease` produces an unsigned APK unless you provide a key. Set these environment variables, or
put the matching properties in a `keystore.properties` file in the project root. Git ignores that file.

| Environment variable | Property |
|---|---|
| `ANDROID_KEYSTORE_FILE` | `storeFile` |
| `ANDROID_KEYSTORE_PASSWORD` | `storePassword` |
| `ANDROID_KEY_ALIAS` | `keyAlias` |
| `ANDROID_KEY_PASSWORD` | `keyPassword` |

</details>

<details>
<summary><b>Publishing a release</b></summary>
<br>

Signed release APKs built from this repo are published on its
[Releases page](https://github.com/office212/obd-scanner-android/releases).

Pushing a version tag starts [`release.yml`](.github/workflows/release.yml), which builds the signed APK, verifies it and
attaches it to a new GitHub Release. To publish a version:

1. Set `versionName` and `versionCode` in [`app/build.gradle.kts`](app/build.gradle.kts). The code is
   `major * 10000 + minor * 100 + patch`, so `0.2.4` is `204`. Minor and patch numbers go up to 99.
2. Merge that change into `main`.
3. Tag the commit and push the tag:

   ```sh
   git tag -a v0.2.4 -m "What changed in this version"
   git push origin v0.2.4
   ```

The message of an annotated tag becomes the release notes. A tag without a message gets a short list of commits instead.
The workflow stops without publishing if the tag does not match the app version, a secret is missing, or the APK's
signature is not from the expected key.

</details>

<details>
<summary><b>How releases are signed</b></summary>
<br>

The signing key is never stored in this repo. The workflow reads it from four GitHub Actions secrets, set under
**Settings → Secrets and variables → Actions**:

| Secret | Contents |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | The keystore file, encoded as Base64 |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password |
| `ANDROID_KEY_ALIAS` | The name of the key in the keystore |
| `ANDROID_KEY_PASSWORD` | The key password |

The keystore is decoded to a temporary file outside the source tree and deleted when the build ends, even if it fails.
Every release must use the same key, or Android will refuse to update the installed app.

</details>

<details>
<summary><b>Continuous integration and contributing</b></summary>
<br>

[`ci.yml`](.github/workflows/ci.yml) runs the unit tests, lint and a debug build on every push and pull request. It uses
no secrets, so it also works for forks.

There is no contributing guide yet. Report bugs and ideas in
[Issues](https://github.com/office212/obd-scanner-android/issues).

</details>

## License and credits

OBD Scanner is licensed under the [MIT License](LICENSE).

English titles for generic trouble codes come from [OBDex](https://github.com/foerbsnavi/OBDex) (data under CC0-1.0).
Libraries used by the app keep their own licenses.

---

<div align="center">

**The OBD-II scanner that separates driving fuel from idling fuel.**

[⬇&nbsp; Download the latest APK](https://github.com/office212/obd-scanner-android/releases/latest)

</div>
