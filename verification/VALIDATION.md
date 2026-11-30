# Podcast app validation

30 November 2026. Native Android app, package dev.kalle.podcasts. Implementation used GPT-6.1 Sol high; a different fresh GPT-6.1 Sol high agent performed the actual cleanup. Reference findings and the detailed requirements are in ../PRODUCT.md. This standalone app has no host alignment stage.

## Build and focused tests

- Ten meaningful JVM tests passed with zero failures: namespaced RSS/Atom, relative media/art URLs, dates/durations, non-feed/DOCTYPE rejection, refresh merging that preserves progress and downloads, independent setting inheritance, custom-order clearing, played filtering and finished-download policy.
- Independent cleanup build and tests passed. Later presentation/inset/accessibility assembly also passed. See cleanup/validation.md and its build logs/XML.
- Final packaging uses resource/code shrinking for the installable release; normal Android Studio Run remains debug. Both use this project's own persistent signing identity. The second UI pass's debug/release builds, release lint and all 10 tests passed in 2m55s. The current APK is 3,992,712 bytes (about 4 MB), versus roughly 66 MB for debug.
- The initial optimized APK installed over the existing emulator app and retained data. A new RSS subscription parsed, artwork rendered, audio downloaded, playback continued in the background (MediaSession PLAYING), Pause worked, and the expanded player sought forward 30 seconds. Initial screenshots: final/release-home.png and final/release-player.png. The current APK received the focused checks recorded in second-pass/REVIEW.md, with current captures in second-pass/.
- Current delivery SHA-256: B584DA85B2C8ADC57477B2C415FDA5B5CB71FB9589EE10F3779AA2C3CA4CE37F. Build log: second-pass/final-build.txt.

## Rendered workflow

Emulator-5554, Android 17, 1080x2400 at density 420. Compact check temporarily used 360dp width with 1.3 font scale; display settings were restored to density 420/font 1.0. No connected physical phone was installed or controlled.

- Fresh launch starts empty. RSS-only creation loaded four isolated feed fixtures and actual cover files. Three columns, corner counts and 99+ rendered. A repeated-add focus defect was corrected; two consecutive additions passed without tapping the field again. Invalid HTML retained the entered URL and showed a local error.
- Hold/drag moved a cover across rows; saved order survived process restart. Feed and player navigation retained browsing context. Full-player accessibility excludes the covered feed.
- Two real four-minute WAVs downloaded into private audio files. Download actions became Play; mini and expanded players played/paused. Seeking forward worked. Player speed 1.5x persisted to the same podcast override and was visible in its settings.
- With the local fixture route disconnected, force-stop/relaunch retained cached artwork and played actual local audio; MediaSession reported PLAYING at 1.5x and position advanced. Cold-start play requests now queue until the controller connects. Ordinary cold playback passed; the exact pre-connection timing race was not deterministically forced.
- Per-field overrides remained independent. Global sort opened Update custom orders too?; Keep custom preserved custom order. A later native Update all cleared the podcast order override and applied global Oldest without changing other fields. Mark all played hid the small test feed's episodes; Mark all unplayed restored them. Unsubscribe Cancel preserved subscription and files.
- Pull refresh discovered and auto-downloaded a newly added episode without downloading the initial archive.
- Final APK's JobScheduler path was forced while the app was in the background using `cmd jobscheduler run -f dev.kalle.podcasts 601`. A second new episode was merged and downloaded successfully without a foreground-service start error.
- An actual eight-second episode reached the end with delete-finished off: played=true, position 8004ms, local file retained. It remained visible with the eye hiding played episodes. Deleting its audio hid that row; the eye revealed it again. Checks used row semantics because its title correctly remained in the persistent player.
- Replaying that episode with delete-finished on reached the actual end: played=true, position 8002ms, local-file reference cleared and file absent from audio storage.
- Confirmed unsubscribe named four downloaded episodes, then removed the subscription, its metadata and all four audio files. Three other fixture subscriptions remained.
- A real HTTPS Planet Money feed subscribed successfully in the native app with 355 audio episodes. Fixtures and this subscription are emulator data only; the shipped app has no seeded subscriptions.

## Evidence and limits

cleanup/home.png, feed.png, full-player.png and keyboard-final.png are settled captures. Compact/larger-text and offline restart captures are in the same folder. final/unsubscribe-confirmation.png records the destructive decision. parent-first-check.md preserves the initial findings and recovered defects.

The requested [second UI pass](second-pass/REVIEW.md) tightened episode actions and metadata, moved expanded descriptions to usable width, exposed saved progress, reduced mini-player height, clarified slider hierarchy, added local speed reset, adapted cover size for larger text, and repaired idle paused seeking. Its exact release APK passed native touch/keyboard/playback checks at ordinary and compact/larger-text sizes.

Long-term battery/vendor scheduling and locked physical-phone listening remain unverified. Android may defer scheduled refresh. No continuous autoplay is implemented: completion stops cleanly. This is an installable personal development build, not a store publication.

Implementation, independent cleanup, parent behavior checks and optimized-APK smoke checks are complete. The temporary fixture server and adb reverse are stopped after verification; they are not needed to use the app with public RSS feeds. Emulator playback was left paused. No personal phone or unrelated app was changed.
