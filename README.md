# OBD Scanner for Android

An offline OBD-II scanner for ELM327 WiFi adapters, built for the **Vgate iCar2 WiFi**. It shows live engine data,
explains trouble codes in plain language, and separates the fuel you spend driving from the fuel you spend idling.

No ads, no accounts, no analytics, no cloud. Data stays on the phone unless you export or share it.

**Kotlin · Jetpack Compose · Material 3 · Room · Coroutines/Flow · English and Hebrew (RTL) · imperial and metric**

### [Download the latest APK](https://github.com/office212/obd-scanner-releases/releases/latest/download/obd-scanner.apk)

All versions and changes are in the public downloads repo,
[office212/obd-scanner-releases](https://github.com/office212/obd-scanner-releases). Requires Android 8.0 or newer.

## Screenshots

All data shown comes from the built-in simulator, not from a real car.

| Live dashboard | Trips by day | Week view | Trip details |
|---|---|---|---|
| <img src="docs/screenshots/01_dashboard_live.png" width="200" alt="Live dashboard with speed, RPM and fuel economy"> | <img src="docs/screenshots/03_trips_day.png" width="200" alt="Trips and idling stops for one day"> | <img src="docs/screenshots/04_trips_week.png" width="200" alt="Driving and idling fuel per day of the week"> | <img src="docs/screenshots/05_trip_detail.png" width="200" alt="Details and route of one trip"> |

| Trouble codes | Emissions readiness | Fuel log | HUD (mirrored) | Hebrew |
|---|---|---|---|---|
| <img src="docs/screenshots/07_codes.png" width="160" alt="Trouble code explained in plain language"> | <img src="docs/screenshots/10_readiness.png" width="160" alt="Emissions readiness monitors"> | <img src="docs/screenshots/06_fuel.png" width="160" alt="Fill-up log and calibration"> | <img src="docs/screenshots/17_hud.png" width="160" alt="Mirrored head-up display"> | <img src="docs/screenshots/he_01_dashboard.png" width="160" alt="Dashboard in Hebrew, right to left"> |

## Honest fuel numbers

A car's average economy mixes long stops into the result, so a day with a lot of waiting looks bad even when the driving
was efficient. This app keeps three numbers apart on the dashboard and in every trip, day and week:

1. **Driving:** economy while driving. Traffic lights and traffic jams count as driving.
2. **Idling:** fuel and money burned in long stops with the engine running (over 90 seconds by default, set per vehicle).
3. **True total:** everything the engine burned.

When a stop passes the threshold, all of it is counted as idling from its first second.

## Features

- **Live dashboard:** speed, RPM, instant and trip economy, coolant, battery, throttle, load, intake temperature and
  fuel level. Gauges can be reordered or hidden.
- **Diagnostics:** stored, pending and permanent codes for each module, plus freeze frames. Each explained code comes
  with its meaning, urgency, common causes and advice. Unknown codes are labelled as unknown, not guessed.
- **Emissions readiness:** all monitors, checked against the New York State inspection rule, with drive-cycle tips.
- **Trips:** day and week views, a route drawn offline without map tiles, and CSV export.
- **Fuel log:** compares real fill-ups with the app's estimate and suggests a calibration factor.
- **Eco coach:** trip score, harsh acceleration and braking, idle alerts and cold-engine guidance.
- **Engine guardian:** warnings for overheating, charging problems, low battery and low fuel.
- **Fuel-waste hints:** evidence-based observations such as lean or rich fuel trims or a thermostat that may be stuck open.
- **Vehicle profiles:** separate trips, fuel log, odometer and settings for each car, matched automatically by VIN.
- **Tools:** HUD mode, 0–60 mph / 0–100 km/h timer, G meter, estimated power, shift light and an expert terminal.
- **Simulator:** try most of the app without a car or an adapter.

## Supported adapter

The app targets the **Vgate iCar2 WiFi (ELM327)**. Other ELM327 WiFi adapters that accept a TCP connection may also work.
Bluetooth and USB adapters are not supported.

1. Plug the adapter into the OBD port and turn the ignition on.
2. In Android's WiFi settings, join the adapter's network, usually `V-LINK` or `WiFiOBD`. If Android says it has no
   internet, dismiss the message and do not choose to stay connected.
3. Close other OBD apps, because the adapter accepts one connection at a time.
4. Open the app and tap **Connect**. The default address is `192.168.0.10:35000`; you can change it in Settings.

Mobile data keeps working: only the app's own socket is tied to the adapter's WiFi network. If a connection fails,
**More → Connection diagnostics** shows each step with the adapter's raw answer.

## Build

You need JDK 17 or newer and the Android SDK with platform 35. Point `ANDROID_HOME` at the SDK, or open the project in
Android Studio.

```sh
git clone https://github.com/office212/obd-scanner-android.git
cd obd-scanner-android
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. No signing setup is needed. To see the app without a
car, tap **Try the simulator** on the first screen.

A local build is signed with your own debug key, so it cannot update a copy installed from the downloads repo.
Uninstalling that copy first deletes its data, so export anything you want to keep.

Run the tests and lint:

```sh
./gradlew test
./gradlew :app:lintDebug
```

### Release signing (optional)

`./gradlew :app:assembleRelease` produces an unsigned APK unless you provide a key. Set these environment variables, or
put the matching properties in a `keystore.properties` file in the project root. Git ignores that file.

| Environment variable | Property |
|---|---|
| `ANDROID_KEYSTORE_FILE` | `storeFile` |
| `ANDROID_KEYSTORE_PASSWORD` | `storePassword` |
| `ANDROID_KEY_ALIAS` | `keyAlias` |
| `ANDROID_KEY_PASSWORD` | `keyPassword` |

## Releases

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

### How releases are signed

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

Release APKs use the package `app.obdscanner`. Builds from the downloads repo and local debug builds use
`app.obdscanner.debug`, so Android treats a release as a separate app and does not carry over existing data.

### Continuous integration

[`ci.yml`](.github/workflows/ci.yml) runs the unit tests, lint and a debug build on every push and pull request. It uses
no secrets, so it also works for forks.

## Project structure

| Module | Contents |
|---|---|
| `obd` | Pure Kotlin: ELM327 session, frame parser, PID, trouble code and VIN decoding, TCP link, simulator |
| `domain` | Pure Kotlin: trip segmentation, fuel estimation, eco coach, engine guardian, trouble code texts |
| `app` | Android: Compose screens, Room database, foreground service, WiFi binding, export |

Good places to start:

- [`TripSegmenter.kt`](domain/src/main/kotlin/app/obdscanner/domain/trip/TripSegmenter.kt) splits driving from idling.
- [`FuelRateEstimator.kt`](domain/src/main/kotlin/app/obdscanner/domain/fuel/FuelRateEstimator.kt) works out fuel use.
- [`FrameParser.kt`](obd/src/main/kotlin/app/obdscanner/obd/elm/FrameParser.kt) decodes single and multi-frame answers.
- [`WifiNetworkBinder.kt`](app/src/main/java/app/obdscanner/connection/WifiNetworkBinder.kt) reaches the adapter while
  mobile data stays on.

## How accurate is the fuel estimate?

Most cars do not report fuel use directly. The app uses the car's own fuel rate when available, then airflow (MAF), then
manifold pressure. Expect an error of about 5–10% with MAF and about 15% with manifold pressure until two full fill-ups
calibrate it. Diesel cars that do not report a fuel rate are not estimated.

## Privacy and safety

- The internet permission is used only for the local connection to the adapter.
- Location is optional. It draws trip routes and lets a connection report include the WiFi network's name.
- Cloud backup is disabled.
- The app is read-only by default. Its one built-in write is **Clear codes**, which asks for confirmation, saves the codes
  first and logs the action.
- The expert terminal can send raw commands. Those that can change the car need a second confirmation and are logged.
- The app does not change odometers, immobilizers, emissions systems or engine tuning.

Do not operate the app while driving. Its results are guidance, not a replacement for a qualified mechanic.

## Third-party data

English titles for generic trouble codes come from [OBDex](https://github.com/foerbsnavi/OBDex) (data under CC0-1.0).
Libraries used by the app keep their own licenses.

## Copyright

Copyright (c) 2026 NOETUC. All rights reserved.
