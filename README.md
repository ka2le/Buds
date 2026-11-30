# Podcasts

Native Android podcast player built with Kotlin, Jetpack Compose and Media3. Android 9 or later; portrait. The app starts empty and subscribes only to RSS/Atom URLs entered by the user.

## Run

Open this folder in Android Studio, allow Gradle sync, select the `app` configuration and run on an Android device or emulator. SDK 36 and JDK 17+ are required (this workspace uses JDK 21). A persistent app-specific development signing key lives at `.signing/debug.keystore`, excluded from Git; it was generated for Podcasts, not copied from another app. Android's debug signing task can generate it at this project-specific path if absent. `build.ps1` also creates it explicitly when needed.

On this computer:

```powershell
./build.ps1
./install.ps1 -DeviceId emulator-5554
```

`build.ps1` runs the JVM contract tests and builds both variants. `dist/Podcasts.apk` is the optimized, directly installable release APK, signed with this project's persistent development key so it can update existing installs. Android Studio Run uses the normal debug variant. Device selection is required by the install script; it never picks a connected phone implicitly. The wrapper uses Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10.00 and Media3 1.8.1. Existing JDK/SDK/Gradle cache are reused by path; generated caches and another app's signing material are not copied.

## Use

- Tap **+**, paste a feed into **RSS URL**, then **Add**. The field stays ready for another URL. **Done** closes it. Adding an existing URL opens its feed.
- Tap podcast artwork to browse it; hold and drag a cover to reorder, or use its accessibility move actions. Pull down to refresh. The eye toggles played episodes; downloaded episodes remain visible.
- Tap the download action for offline audio. Progress and cancellation stay on that row. A completed download becomes Play. The overflow offers Stream, played state and delete actions. Tap episode text to expand its description and exact date.
- Tap the mini player to expand it. Collapse/back returns to the same browsing task. Playback supports seeking, −15/+30 seconds, −60/+60 seconds and speed from 0.5× to 3×. Playback speed in the player edits the same podcast override as its settings.
- General and podcast settings edit directly. Each podcast field inherits independently until customized; **Use default** resets that field. Global order changes offer **Keep custom** or **Update all** when custom orders exist.

## Storage and lifecycle contracts

Application ID: `dev.kalle.podcasts`. `files/library.json` is written with Android `AtomicFile`; RSS merges preserve existing progress, played flags, downloaded files and episodes that leave rolling feeds. A damaged state file is preserved to a `library-recovery-*.json` copy and reported visibly, with Retry and Continue. Audio lives in app-private `files/audio/{episodeId}.audio`; incomplete `.part` files do not count as downloads.

Media3 `MediaSessionService` owns playback, audio focus, headset disconnection, notification controls and real episode metadata. The activity connects only while started and guards stale asynchronous results, retries failed connections and provides explicit recovery. Selection and progress persist; relaunch restores paused, without starting network/audio playback. Playback completion marks played once and stops. With delete-finished enabled, active decoding stops before the local audio file is removed. Continuous autoplay is intentionally absent.

Manual/visible refresh downloads use a foreground data-sync service. Scheduled network-constrained refresh runs with Android JobScheduler about every six hours; any auto-downloads discovered there execute within that job rather than attempting a prohibited background foreground-service start. Android may defer or interrupt scheduled jobs and foreground downloads according to device policy. A canceled/interrupted partial file is never shown as available offline. Automatic downloads only include new episodes discovered after initial subscription, never the initial archive.

Unsubscribe cancels and joins that feed's download jobs, detaches only its active source and deletes only its stable-ID audio/partial files. Downloads require a confirmation; without downloaded files, local Undo is offered. There are no accounts, catalogues, production demo subscriptions, analytics or external storage permissions.

## Verification

Focused JVM tests cover namespaced RSS and Atom, relative URLs, identifiers, durations/dates, HTML descriptions, hostile/non-feed input, merge retention, independent inheritance, global sort override handling, played filtering and completion/deletion policy.

```powershell
$env:JAVA_HOME = 'E:/Codex/BedtimePlayer/.tools/jdk/jdk-21.0.12.1+1'
$env:GRADLE_USER_HOME = 'E:/Codex/BedtimePlayer/.tools/gradle-home'
./gradlew.bat testDebugUnitTest assembleDebug
```

The [validation record](verification/VALIDATION.md) covers the independent UI cleanup, emulator workflows, offline playback/art, completion/deletion policy, scheduled refresh/downloads and a live HTTPS RSS subscription. Screenshots and development-only fixture tools are under `verification/`. To run fixtures, start `python verification/tools/fixture_server.py`, use `adb -s emulator-5554 reverse tcp:8765 tcp:8765`, and enter `http://127.0.0.1:8765/feed/field.xml`. Physical-phone listening and long-term vendor scheduling remain unverified.
