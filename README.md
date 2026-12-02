# ParkMark

A Java Android app for remembering where you parked, adding photos and notes, finding your car, and tracking parking deadlines and permits. The four main screens follow the Checkpoint 3 design: **Home, Parking, Alerts, and Map**.

## Run in Android Studio

1. Clone this repository and open the **ParkMark root folder**, which contains `settings.gradle.kts`.
2. Use an Android Studio version compatible with **Android Gradle Plugin 9.4.1**. Select **JDK 21** as the Gradle JDK under Settings / Build, Execution, Deployment / Build Tools / Gradle. The project no longer forces a machine-specific Java 25 download.
3. In SDK Manager, install **Android SDK Platform 37.0**, **SDK Build-Tools 36.0.0**, and Platform-Tools. Let Gradle sync finish; the first build needs internet access to download dependencies.
4. Choose an Android device or AVD running **API 24 or later**. A Google Play / Google APIs emulator image supports Google location services and Maps. Enable device Location and set an emulator location before testing GPS.
5. Press **Run**. The app launches with an honest empty state; no sample address, permit, countdown, or car photo is saved automatically.

The same source works on Ubuntu, Windows, and macOS. Each computer keeps its own SDK path and Maps key in `local.properties`. That file is ignored by Git. Do not copy somebody else's SDK path.

### Embedded Google map

The embedded preview requires a Google Cloud project with **Maps SDK for Android enabled**, the required billing setup, and a restricted Android API key. Follow [Google's Maps SDK setup instructions](https://developers.google.com/maps/documentation/android-sdk/get-api-key).

Add this to your existing, untracked `local.properties`:

```properties
MAPS_API_KEY=your_own_maps_android_key
```

Alternatively, set the `MAPS_API_KEY` environment variable before building. Environment configuration takes precedence. Never put a real key in `local.properties.example` or commit `local.properties`.

Restrict the key to the package `com.example.parkmark` and the SHA-1 fingerprint printed by `./gradlew signingReport` (`.\gradlew.bat signingReport` on Windows). Each developer's debug certificate may have a different fingerprint. Configure each authorized fingerprint in Google Cloud.

Without a configured key the Map tab displays an explanatory message. Saving coordinates, notes, photos, timers, and permits still works. **Navigate to Car** uses a fresh device GPS fix as the starting point and opens walking directions to the saved parking coordinates in Google Maps, with a browser fallback. If the current location is unavailable, Maps can still select the starting point. A configured but invalid key must be corrected in Google Cloud; inspect Logcat for Google Maps authorization errors.

## Features

| Screen / action | Behavior |
| --- | --- |
| Home location button | Opens a New parking form with the phone’s GPS location, up to five optional camera/gallery photos, garage name, level, space, and notes. Save Parking commits the complete session and returns Home, which shows the current parking details and a shortcut to its photos. Cancelling keeps the previous parking unchanged. |
| Home current parking | Copy location link copies the saved Google Maps coordinates and shows Location copied. |
| Parking tab | Shows the current saved address, every saved photo as a tappable thumbnail, and separate garage name and level details. Edit parking opens the editing form; Save Details returns to the summary. |
| Update Location | Refreshes the existing session's coordinates and address while preserving its details, photos, and timer. |
| Photos | Tap + to take a camera photo or import an image (up to five per parking spot), stores a private resized copy, browses all photos, removes photos, and optionally deletes a copy after 1, 7, or 30 days. The original gallery image is never deleted. |
| Finish Parking | Ends the current session, cancels its alarms, and retains its history. |
| Set / Modify time | Choose exactly one action: set total remaining time, add time, or remove time. Remaining time is capped at 24 hours; removal cannot exceed the time left. Editable defaults: 30 minutes and a reminder 10 minutes before expiry. |
| Alerts / Subscriptions | Adds, edits/renews, and removes multiple parking permits, each with its own expiry date and reminder. New permits require an explicit end date; the picker opens on today with no end date preselected in the form. Dates remain saved after closing the app. |
| Map | Shows the current parked-car marker and opens walking directions to that exact coordinate. |
| Menu | Opens parking history (including previous photos and directions) and reminder settings. |

A timer or permit is a reminder record. It **does not purchase, pay for, or renew parking** with a parking provider.

## Data and architecture

- **Room / SQLite** stores `users`, `parking_locations`, `photos`, `parking_timers`, and `parking_permits`, with indexed foreign keys and cascading child relationships. A unique `locationId` on the timer table enforces at most one timer per location.
- An internal local user record owns this device's locations and permits; there is no profile menu or About page. The design does not specify a login/backend, so no online authentication or account synchronization is claimed.
- `ParkRepository` serializes writes on one background executor and publishes database snapshots through `LiveData`. The UI never opens a database on its main thread.
- `LegacyParkingImporter` imports a valid parking location, notes, save time, and photo URI from the earlier `ParkMarkParking` SharedPreferences once. Existing preferences are retained; new writes go to Room. Legacy gallery images still depend on the URI access granted by the old version; newly added images are copied privately.
- New photos live in `files/photos/`. Camera capture uses a `FileProvider` limited to `cache/camera/`; no broad photo-library permission is needed.
- `Reminders` reconciles persisted deadlines after writes, app resume, device reboot, app replacement, clock changes, and exact-alarm permission changes. Notification delivery flags prevent repeats. A delayed wake-up sends an expiry notice instead of an obsolete advance warning.
- `ParkingMap` manages the embedded map lifecycle as tabs change. GPS uses a cancellable fresh-location request; use the device’s Location settings and retry if it is unavailable. Address lookup is optional and falls back to valid coordinates when offline.
- Room's version 1 and 2 schemas are checked in under `app/schemas`. Version 2 adds a separate garage name while preserving existing garage/level text, parking history and photos. Future schema changes should increment the database version and add a migration; destructive migration is not enabled.

Important code sections include English comments explaining their responsibilities.

## Reminder permissions

On Android 13+, allow notifications when saving a timer or permit. Use **Reminder settings → Notifications** if permission or the notification channel is disabled.

On Android 12+, **Reminder settings → Precise alarms** can grant exact timing. Without that access, ParkMark uses Android's inexact alarm fallback and displays a message that delivery can be delayed. Countdowns still use the saved absolute deadline. Android may restrict reminders while the app is force-stopped; reopen it to reconcile saved alarms. Do not rely on a notification as proof of paid parking.

## Build and verify

From the project root on Ubuntu/macOS:

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
```

On Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
```

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release output is **unsigned**; no release keystore or signing secret is included.
- Unit test report: `app/build/reports/tests/testDebugUnitTest/index.html`
- Lint report: `app/build/reports/lint-results-debug.html`
- GitHub Actions runs the same checks and publishes the debug APK and test reports as workflow artifacts. CI builds use an empty Maps key.

The automated suite uses JUnit and Robolectric to test database relationships, legacy import, persistence after database reopen, countdown boundaries, alarm scheduling/deduplication/cancellation, independent permit reminders, photo retention/private-copy persistence, and actual activity tab/edit flows. Robolectric is not an AVD: real GPS, camera apps, permission dialogs, Google Maps tiles, and reboot delivery still need device testing. See [the demonstration checklist](docs/DEMO_CHECKLIST.md).

## Final assignment requirements

| Requirement | Implementation | What to show in the video |
| --- | --- | --- |
| Portrait and landscape | Activities have no orientation lock. MainActivity saves the selected tab/editor; registration saves draft coordinates and photos, and a ViewModel retains pending saves. Content uses scrollable layouts. | Rotate on each tab and while entering parking details; check that fields, photos and controls remain usable. |
| Multiple screens | Home, Parking, Alerts and Map, plus a separate New parking form. | Navigate between all screens and return to the saved parking summary. |
| Input validation and error handling | Valid GPS coordinates are required; photo count is capped at five; text lengths are limited; timer adjustments enforce 1–1440 minutes and at most 24 hours remaining; removal cannot exceed remaining time; permit dates and reminder offsets are validated. | Try saving without GPS, an invalid timer adjustment, and a permit without an end date. |
| Collect and store user data | Room/SQLite stores parking details, coordinates, timer deadlines, permits and photo records. Imported photos are copied into private app storage. | Save details and a photo, close the app, relaunch it, and show the same saved data. |
| User feedback | Toasts, field errors and confirmation dialogs explain results, validation failures and destructive actions. | Copy a location link, show “Location copied”, and demonstrate an input error and a cancel/remove confirmation. |

These requirements are represented in the code. A successful build or automated test does not replace a visual portrait/landscape and GPS check on an emulator or phone. Temporary dialogs may close when the activity is recreated; check your demonstration flow before recording.

### Timer and permit behavior

- New timer defaults: 30 minutes and a warning 10 minutes before expiry; both are editable.
- Modify time offers one action at a time: set total remaining time, add time, or remove time. The result cannot exceed 24 hours. Use Cancel timer to end it immediately.
- A new permit has no preselected end date. Its picker opens on today, and the selected date stays valid through that day's end in the device time zone. The default permit warning is seven days before expiry; choose fewer days for a nearer date.
- Home → Current parking → Copy location link copies a Google Maps link for the saved coordinates. This button is absent from the create/edit forms.

### Submission and recording

Submit **two separate ZIP files**: one containing the project directory and another containing only the demonstration video. The video must visibly cover all five requirements above, including rotation and persistence after closing/relaunching.

Include `app`, Gradle files, the `gradle` wrapper folder, `gradlew`, and `gradlew.bat` in the project ZIP. Exclude `.git`, build outputs, `.gradle`, and private `local.properties`. Include `local.properties.example` and explain Maps key setup to the person running the app. Do not include your API key in the ZIP.

See [the final submission guide](docs/FINAL_SUBMISSION.md) and [the device checklist](docs/DEMO_CHECKLIST.md). Record the video on your own emulator or phone; this repository does not contain a completed demonstration recording.
