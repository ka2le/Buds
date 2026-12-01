# Playback groups and settings overlay validation

30 November 2026. Native Android, emulator-5554 only.

## Behavior

Settings now overlays the mounted home/feed/player, exposing 28dp on the left. The existing top-right settings button dismisses it; exposed content taps dismiss without operating the content underneath. Group navigation preserves settings scroll. Back first cancels a transfer, then returns to settings, then dismisses; feed selection and RSS drafts remain mounted.

Playback groups are unnamed ordered blocks independent of the home cover order. Drop onto a podcast to join, at its top/bottom edge to order, or into a gap to separate. Shared boundaries show membership; singleton blocks are isolated. Long-press drag has lift/haptic feedback, target feedback and edge scrolling; row menus and accessibility actions provide equivalents. Existing and new subscriptions start isolated.

Playback drains the current podcast's unplayed downloads in its effective episode order. It then checks other members of that same group from highest priority downward, applying each member's episode order. It never streams a continuation or crosses a group boundary. The existing global continuation switch still disables all automatic continuation.

## Checks

- 18 JVM contract tests passed, zero failures/errors (playback-groups-final-debug.txt and app/build/test-results/testDebugUnitTest/TEST-dev.kalle.podcasts.PodcastContractsTest.xml).
- Debug and optimized release builds passed. Final release log: ../playback-groups-back-fix-release.txt.
- Native drag grouped Beta with Alpha, inserted Gamma first, and reordered Beta above Gamma/Alpha. Touch actions separated/regrouped Gamma. Saved layout survived process restart. Overlay toggle and exposed-left-content dismissal passed. Initial evidence: ../playback-groups-emulator.txt (its later exact-label fixture failure was repaired in the helper).
- Actual local WAV completion through PlaybackService passed Alpha1 → Alpha2 → Beta2 → Beta1 → Gamma1, then stopped with Solo1 still unplayed. Beta uses newest-first and outranks Gamma; Alpha's own queue takes precedence over both. Independent Solo completion and global continuation-off also stopped without another episode. Evidence: ../playback-groups-audio.txt; helper ../tools/playback_groups_check.py.
- Context checks verified closing settings by toggle and system Back preserves selected episodes, full-player settings returns to the same full player with feed selection intact, and an entered RSS draft survives settings. The context check caught callback registration ordering stealing Back; mounted home/feed handlers are now explicitly disabled while covered. Evidence: ../playback-groups-context.txt (selection/player passes), ../playback-groups-draft.txt (draft pass). The first draft check typed before focus arrived; the helper now waits for the input field before typing.
- Final 360dp/font1.3 grouping-help, transfer cancellation, grouping action and dismissal check passed after allowing the native row popup to finish closing before Back. See ../playback-groups-compact.txt, final-compact-groups-help.png and final-compact-grouped.png.
- The original emulator library was restored and checked for exact equality before installing the final release, and temporary app audio/OS-temp backup were removed. Final release installed successfully and opened general settings → playback groups with all five original subscriptions ungrouped; the settings toggle returned to home. See release-groups.png. Display density420/font1.0 restored.
- Independent alignment and cleanup passes implemented scroll/focus/Back continuity, target-gap correction, on-demand grouping help, compact transfer controls, and host navigation styling.

## Artifact

`dist/Podcasts.apk`, 4,086,444 bytes. SHA-256: E628B5E706E342FAA3F6318AB5CF8D45822B77FC2B787E3529CF78EA4DCC1DC4.

## Environment notes

The emulator's Android 17 debug cold starts intermittently produced RefreshJob startup ANRs; app-only excerpts are in startup-anr-excerpts.txt. Older records predate this change. Representative stacks wait in Android's HardwareRenderer; no grouping/queue crash was logged. Waiting for the process to warm and dismissing the Android dialog allowed the native workflows and actual playback-completion checks above to pass. The test helper waits for transitions rather than assuming fixed startup latency. Physical-phone listening is not verified by this pass.
