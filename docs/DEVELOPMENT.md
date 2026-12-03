# Buds development guide

Native Android podcast player built with Kotlin, Jetpack Compose and Media3. Android 9 or later; portrait. The app starts empty and subscribes only to RSS/Atom URLs entered by the user.

## Run

See the [main README](../README.md#build-from-source) for prerequisites and portable build commands. `build.ps1` runs the JVM contract tests and builds both variants, copying the optimized release to `dist/Buds.apk`. `install.ps1` requires an explicit device ID.

The Gradle wrapper uses Gradle 8.13, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10.00 and Media3 1.8.1. Both variants use the project's local `.signing/debug.keystore`, excluded from Git. A new clone generates its own development key; official downloads use the maintainer's retained key so they can update existing official installs.

## Use

- Settings is always the top-right button. On home, the large **+** at the top left opens the feed field; paste a URL and tap **Add**. The field stays ready for another URL and the **+** becomes **×** to close it. Adding an existing URL opens its feed.
- Tap a cover to browse it; hold and drag a cover to reorder, or use its accessibility move actions. Pull down to refresh. A notch in the cover's corner counts unplayed episodes (99+); while an episode plays, its podcast's cover shows the icon's sound waves. Covers without art show the title. The eye toggles played episodes; downloaded episodes remain visible.
- Tap the download button for offline audio. Its outline fills as it downloads; tap it to cancel. A completed download becomes Play. Downloading or playing a played episode marks it unplayed again (from the start). Swipe an episode toward the start to mark it played or unplayed; marking played offers Undo, and delete-finished waits until that Undo has passed. The three-bean menu offers Stream now, played state and Delete download. Tap episode text to expand its description and exact date. Started episodes show the time left and a progress sliver under their art. In Downloaded, the podcast name opens that podcast. Tap the **Downloaded** header to hide or show its episodes; that choice survives navigation and relaunch.
- In a podcast's episode menu, **Select episode**, **Select all above** and **Select all below** start selection. Ranges include that episode and follow the visible order, excluding hidden episodes. Checkboxes or episode text adjust the selection; the page's three-bean menu offers **Delete all selected**, **Mark as played**, **Mark as unplayed** and **Download** when applicable. Deleting removes downloaded audio, retaining feed entries; deleting downloads directly or through delete-finished asks first. Back or × clears the selection.
- The header checkbox selects all visible episodes; a partial selection shows a dash, and tapping a fully checked box clears selection. Podcasts with more than 50 visible episodes have an orange scrollbar at the right: drag its pod-shaped handle or tap the track to move quickly, including straight to either end.
- Tap the mini player to expand it; the chevron, Back or pulling down collapses it. The full player has −60/−15/Play/+30/+60 with the seek line at the bottom, the speed chip and episode settings (Go to podcast, Podcast settings, Download/Delete download, Mark played) top right. The podcast name under the title opens it too. Speed runs 0.5× to 3× in 0.05 steps and edits the same podcast override as its settings. The notification and lock screen show −15/+30; headset next/previous skip forward/back.
- When an episode ends, its podcast’s next unplayed download starts in that podcast’s episode order. Once that podcast is exhausted, playback checks its **Playback groups** from top to bottom and starts the highest-priority podcast with an unplayed download. Ungrouped podcasts stop after their own downloads. The global **Play the next download when an episode ends** switch remains on by default.
- Settings opens over the current screen with a strip of content visible at the left. Tap that strip, the top-right Settings button again, or Back to dismiss. **Playback groups** opens an unnamed, ordered list: hold and drag onto another podcast to group them, near a row’s edge to reorder, or into the gap between groups to separate. A shared boundary identifies a group. Tap a podcast for equivalent ordering/grouping actions; edits persist immediately. Home cover order is independent.
- General and podcast settings edit directly. Each podcast field inherits independently until customized; **Use default (value)** resets that field. Global order changes offer **Keep custom** or **Update all** when custom orders exist. **Mark all played** asks first when it would delete downloads. Podcast settings show the feed URL; tap to copy.

## Storage and lifecycle contracts

Application ID: `dev.kalle.podcasts`. `files/library.json` is written with Android `AtomicFile`; RSS merges preserve existing progress, played flags, downloaded files and episodes that leave rolling feeds. A damaged state file is preserved to a `library-recovery-*.json` copy and reported visibly, with Retry and Continue. Audio lives in app-private `files/audio/{episodeId}.audio`; incomplete `.part` files do not count as downloads.

Artwork is saved independently in app-private `files/artwork/`. Once fetched, subscription covers and downloaded-episode art are protected from cache eviction. Feed refreshes that omit artwork retain the saved art URLs. Memory and disk hits do not wait for unrelated image requests or audio downloads.

Media3 `MediaSessionService` owns playback, audio focus, headset disconnection, notification controls and real episode metadata. The activity connects only while started and guards stale asynchronous results, retries failed connections and provides explicit recovery. Selection and progress persist; relaunch restores paused, without starting network/audio playback. Playback completion marks played once, then continues with the first unplayed download in the current podcast’s effective episode order. After exhausting that podcast, only members of its playback group are eligible, in group priority order; without an eligible download or with continuation disabled, it stops. Playback groups persist independently of home cover order; existing and new subscriptions start ungrouped. With delete-finished enabled, active decoding stops before the local audio file is removed.

Headphone next/previous mean +30/−15 seconds. The manifest media-button receiver and Media3 playback-resumption callback allow an explicit headphone Play command to restart a stopped service using the saved episode, position and effective speed. The receiver normalizes wired headset-hook presses to Play/Pause for Media3 1.8.1's service-start path; active-session tap handling stays with Media3. Opening the app alone still restores paused.

Manual/visible refresh downloads use a foreground data-sync service. Scheduled network-constrained refresh runs with Android JobScheduler about every six hours; any auto-downloads discovered there execute within that job rather than attempting a prohibited background foreground-service start. Android may defer or interrupt scheduled jobs and foreground downloads according to device policy. A canceled/interrupted partial file is never shown as available offline. Automatic downloads only include new episodes discovered after initial subscription, never the initial archive.

Unsubscribe cancels and joins that feed's download jobs, detaches only its active source and deletes only its stable-ID audio/partial files. Downloads require a confirmation; without downloaded files, local Undo is offered. There are no accounts, catalogues, production demo subscriptions, analytics or external storage permissions.

## Verification

Focused JVM tests cover namespaced RSS and Atom, relative URLs, identifiers, durations/dates, HTML descriptions, hostile/non-feed input, merge retention, independent inheritance, global sort override handling, played filtering, completion/deletion policy, the play-next queue and the compact time/age/speed formats.

```powershell
./gradlew.bat testDebugUnitTest assembleDebug
```

The [validation record](../verification/VALIDATION.md) covers the independent UI cleanup, emulator workflows, offline playback/art, completion/deletion policy, scheduled refresh/downloads and a live HTTPS RSS subscription. Screenshots and development-only fixture tools are under `verification/`. To run fixtures, start `python verification/tools/fixture_server.py`, use `adb -s emulator-5554 reverse tcp:8765 tcp:8765`, and enter `http://127.0.0.1:8765/feed/field.xml`. Physical-phone listening and long-term vendor scheduling remain unverified.
