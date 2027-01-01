<p align="center">

## Android 1.0.4

Revisit listening history, reconnect a specific playback output and start a sleep timer from Blund. Improvements also cover feed errors, duplicate titles and podcast notes.

[Download the latest release](https://github.com/ka2le/Buds/releases/latest)

### Earlier release — 8 December 2026

Podcast notes linked to Sir Knote, local audio clip export, bounded artwork caching, podcast metadata and redirect recovery, alongside current audio output and listening controls. See [verified 1.0.2 source and APK notes](RELEASE-2026-12-08.md).
  <img src="docs/icon.png" width="112" alt="Buds — two beans talking">
</p>

<h1 align="center">Buds</h1>
<p align="center">Your podcasts, at your pace.</p>
<p align="center">
  A native Android podcast player with offline downloads, thoughtful playback controls,<br>
  and a library built from the feeds you choose.
</p>
<p align="center">
  <a href="https://github.com/ka2le/Buds/releases/latest/download/Buds.apk"><b>Download Buds for Android</b></a>
  · <a href="https://github.com/ka2le/Buds/releases">All releases</a>
  · <a href="https://github.com/ka2le/Buds/issues">Report an issue</a>
</p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-9%2B-F0A15A?logo=android&logoColor=16171A" alt="Android 9 or later">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack_Compose-B6D7F1" alt="Kotlin and Jetpack Compose">
  <a href="https://github.com/ka2le/Buds/actions/workflows/android.yml"><img src="https://github.com/ka2le/Buds/actions/workflows/android.yml/badge.svg" alt="Android build"></a>
</p>

## Listen your way

- **Bring your own feeds.** Subscribe by RSS or Atom URL. Arrange podcast covers with a hold and drag, and pull down to refresh.
- **Take episodes offline.** Download with one tap, keep artwork available offline, and pick up where you left off. Streaming is available from the episode menu.
- **Stay in control.** A persistent mini player expands into a full player with seeking, short and long skips, and playback speeds from 0.5× to 3×. Notification, lock-screen and headset controls keep audio within reach.
- **Keep each show how you like it.** Playback speed, automatic downloads, finished-episode cleanup and episode order inherit your defaults until you customize that podcast.
- **Let the next download follow.** Continue through a podcast's unplayed downloads, then through an ordered playback group. Podcasts outside that group stay separate.
- **Manage a backlog quickly.** Hide played episodes, swipe to mark them, select ranges for bulk actions, and scrub through long episode lists with the scrollbar.

Buds has no account, built-in podcast catalogue or analytics. It starts with an empty library and connects directly to the feed and media hosts you choose. Ads included in a podcast's audio remain part of that audio.

## A look inside

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/library.png" width="290" alt="Podcast covers above downloaded episodes"><br><b>Your library and offline episodes</b></td>
    <td align="center"><img src="docs/screenshots/episodes.png" width="290" alt="Episode selection and bulk actions with a persistent mini player"><br><b>Episode actions where you need them</b></td>
  </tr>
</table>

Screenshots use development fixture feeds. The installed app includes no sample subscriptions.

## Download and install

1. On your Android phone, [download **Buds.apk**](https://github.com/ka2le/Buds/releases/latest/download/Buds.apk).
2. Open the file. If Android asks, allow your browser or file manager to **install unknown apps**, then confirm the installation.
3. Open **Buds**, tap **+**, paste a podcast's RSS/Atom feed URL and tap **Add**.

**Requires Android 9 or later.** The APK is available from GitHub Releases; Google Play is not required. Each release includes a SHA-256 checksum file.

To update, install the new APK over the old version. Official builds retain the same signing identity and package (`dev.kalle.podcasts`), including earlier builds named **Podcasts**. Keep the existing app installed to retain its library and downloads. Independently built APKs use a different local signing key and cannot replace official builds directly.

## Getting started

Tap a podcast cover to browse episodes. The download button becomes Play once the audio is ready; the episode menu also offers **Stream now**. Tap episode text for its full description and date.

Tap the mini player to expand it. Collapse it to return to browsing. Settings is always at the top right; each podcast can inherit or override your general settings. **Playback groups** lets you decide which podcasts can continue into one another.

In the full player, tap **Sleep timer · Off** to choose 5, 15, 30 or 60 minutes of listening, or **End of episode**. Pause time does not count. The active timer offers **+5 min** and **Off**; expiry pauses and keeps your position and download without marking the episode played or starting the next one. It stays active while browsing or in the background, and resets to Off if the playback service restarts.

Auto-download is off initially and only picks up new episodes discovered after subscribing. Finished-download cleanup and automatic playback continuation are on initially. Android may defer background refresh according to battery and device policy.

## Build from source

Buds is built with Kotlin, Jetpack Compose, Material 3 and Media3. It targets Android SDK 36 and supports Android 9 (API 28) onward.

You'll need **JDK 17+** (JDK 21 recommended), **Android SDK 36** and an SDK path configured through Android Studio, `ANDROID_HOME` or your untracked `local.properties`.

```sh
git clone https://github.com/ka2le/Buds.git
cd Buds
```

Open the project in Android Studio, sync Gradle, select **app** and run. Or use the included Gradle wrapper:

```sh
# macOS / Linux
bash ./gradlew testDebugUnitTest assembleDebug assembleRelease

# Windows
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

On Windows, the convenience script runs the tests, builds both variants and copies the optimized APK to `dist/Buds.apk`:

```powershell
./build.ps1
./install.ps1 -DeviceId emulator-5554
```

Direct Gradle output is under `app/build/outputs/apk/`. A project-local development signing key is generated at `.signing/debug.keystore` when needed. Keys, SDK paths, build outputs and local research are excluded from Git. Back up your key if you distribute your own builds and want to update them later.

| Part | Location |
| --- | --- |
| Android app and resources | [`app/src/main/`](app/src/main/) |
| Feed, storage and playback contract tests | [`app/src/test/`](app/src/test/) |
| Architecture and detailed interaction guide | [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) |
| Product requirements | [`PRODUCT.md`](PRODUCT.md) |
| Emulator checks and known limits | [`verification/VALIDATION.md`](verification/VALIDATION.md) |
| Launcher icon source and exploration | [`design/icon-exploration/`](design/icon-exploration/) |

GitHub Actions runs JVM tests, release lint and an optimized build. Existing verification records cover emulator playback, offline audio and artwork, selection, playback groups and navigation. Physical-device listening and long-term vendor scheduling remain unverified; intermittent Android 17 emulator cold-start ANRs are recorded in the [playback-group validation](verification/playback-groups/VALIDATION.md).

## Feedback

[Open an issue](https://github.com/ka2le/Buds/issues) with your Android version, what you expected and the steps to reproduce it. Include a feed URL when it helps, after removing any private access tokens.

## Latest update — 3 December 2026

Optional listening-duration or end-of-episode sleep timer, with +5 minutes and Off. Expiry preserves position, download and unplayed state without advancing the queue.

[Download the latest APK](https://github.com/ka2le/Buds/releases/latest/download/Buds.apk) · [Changes and verification](docs/RELEASE-2026-12-03.md)
